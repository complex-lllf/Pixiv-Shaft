package ceui.pixiv.wearos

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.net.URLEncoder
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject

/**
 * 内置内核的**节点管理**：列表 / 手动切换 / 延迟测速。
 *
 * <p>走 mihomo 的 RESTful 控制口（`external-controller`，默认 `127.0.0.1:9090`，
 * 端口与 `secret` 由 [WatchMihomo] 从导入的 YAML 里解析）：
 * - `GET  /proxies` 拿策略组与组内节点；
 * - `PUT  /proxies/<组名>` 切节点（body `{"name":"..."}`）；
 * - `GET  /proxies/<节点名>/delay` 测单个节点延迟。
 *
 * <p>机场订阅的 YAML 会把「剩余流量 / 到期时间 / 官网」这类**信息节点**塞进策略组，
 * 它们不可切换，这里统一按关键字过滤掉，避免选到就把网络打断。
 */
object MihomoNodes {

    /** 当前操作的策略组（优先 `PROXY`，其次 `GLOBAL`，再不行取第一个 Selector）。 */
    var activeGroup: String by mutableStateOf("PROXY")
        private set

    /** 过滤后的可选节点，顺序与 YAML 里一致。 */
    var availableNodes: List<String> by mutableStateOf(emptyList())
        private set

    /** 订阅里所有可切换的组（`Proxy` / `Auto` 之类），顺序按 YAML。 */
    var groups: List<String> by mutableStateOf(emptyList())
        private set

    /** 组里当前生效的节点。 */
    var selectedProxy: String by mutableStateOf("")
        private set

    var testingDelays: Boolean by mutableStateOf(false)
        private set

    /** 节点名 → 延迟（ms），测速超时记为 -1。 */
    val nodeDelays = mutableStateMapOf<String, Int>()

    private const val DELAY_TEST_URL = "https://www.gstatic.com/generate_204"

    private val invalidKeywords = listOf(
        "剩余", "套餐", "到期", "重置", "官网", "网址", "导航", "联系", "客服",
        "Traffic", "Expire", "Remaining", "Reset", "Website",
    )

    private val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(3, TimeUnit.SECONDS)
            .readTimeout(6, TimeUnit.SECONDS)
            .build()
    }

    private fun isValidNode(name: String): Boolean =
        name.isNotBlank() && invalidKeywords.none { keyword -> name.contains(keyword, ignoreCase = true) }

    private fun baseUrl(): String = "http://127.0.0.1:" + WatchMihomo.controllerPort

    private fun Request.Builder.authorized(): Request.Builder {
        val secret = WatchMihomo.controllerSecret
        if (secret.isNotEmpty()) {
            header("Authorization", "Bearer " + secret)
        }
        return this
    }

    private fun encode(value: String): String = URLEncoder.encode(value, "UTF-8").replace("+", "%20")

    /**
     * 从内核拉一次节点列表。
     *
     * @param restoreSaved 是否把上次手动选的节点恢复回来（内核刚启动时用 true）
     * @return 是否成功拿到策略组
     */
    suspend fun sync(
        restoreSaved: Boolean = false,
        groupOverride: String? = null,
    ): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            val body = client.newCall(Request.Builder().url(baseUrl() + "/proxies").authorized().build())
                .execute()
                .use { response ->
                    if (!response.isSuccessful) {
                        return@runCatching false
                    }
                    response.body?.string().orEmpty()
                }
            val root = JSONObject(body).optJSONObject("proxies") ?: return@runCatching false

            // 收集可切换的组：优先用 YAML 里定义的顺序，其余 Selector 组排在后面。
            val ordered = buildList {
                WatchPrefs.mihomoGroups.split('\n').forEach { name ->
                    if (name.isNotBlank() && root.optJSONObject(name)?.optJSONArray("all") != null) {
                        add(name)
                    }
                }
                val keys = root.keys()
                while (keys.hasNext()) {
                    val key = keys.next()
                    if (key in this) {
                        continue
                    }
                    val obj = root.optJSONObject(key) ?: continue
                    if (obj.optString("type") == "Selector" && obj.optJSONArray("all") != null) {
                        add(key)
                    }
                }
            }
            groups = ordered

            val lastGroup = WatchPrefs.mihomoLastGroup
            val group = when {
                groupOverride != null && root.optJSONObject(groupOverride) != null -> groupOverride
                lastGroup.isNotEmpty() && root.optJSONObject(lastGroup)?.optJSONArray("all") != null -> lastGroup
                else -> pickGroup(root)
            } ?: return@runCatching false
            WatchPrefs.mihomoLastGroup = group
            val groupObj = root.optJSONObject(group) ?: return@runCatching false
            val all = groupObj.optJSONArray("all") ?: return@runCatching false

            val nodes = buildList {
                for (index in 0 until all.length()) {
                    val name = all.optString(index)
                    if (isValidNode(name)) {
                        add(name)
                    }
                }
            }
            activeGroup = group
            availableNodes = nodes

            val saved = WatchPrefs.mihomoSelectedNode
            val now = groupObj.optString("now")
            when {
                restoreSaved && saved.isNotEmpty() && nodes.contains(saved) -> {
                    if (now == saved) {
                        selectedProxy = saved
                    } else {
                        select(saved)
                    }
                }
                isValidNode(now) -> selectedProxy = now
                nodes.isNotEmpty() -> select(nodes.first())
            }
            true
        }.getOrDefault(false)
    }

    /**
     * 策略组挑选。
     *
     * <p>**优先用订阅 YAML 里自己定义的组**（顺序即 YAML 顺序）—— 规则实际命中的就是它们。
     * 之前直接挑 `GLOBAL`，那是 mihomo 内置的全量组，在里面点节点并不会改变实际分流，
     * 用户会以为「选了没效果」。
     */
    private fun pickGroup(root: JSONObject): String? {
        for (name in WatchPrefs.mihomoGroups.split('\n')) {
            if (name.isBlank()) {
                continue
            }
            val obj = root.optJSONObject(name) ?: continue
            if (obj.optJSONArray("all") != null) {
                return name
            }
        }
        if (root.optJSONObject("PROXY")?.optJSONArray("all") != null) {
            return "PROXY"
        }
        val keys = root.keys()
        while (keys.hasNext()) {
            val key = keys.next()
            if (root.optJSONObject(key)?.optString("type") == "Selector") {
                return key
            }
        }
        return null
    }

    /** 切换当前操作的策略组（只影响这一页显示/改哪个组，不改变规则分流）。 */
    suspend fun switchGroup(name: String): Boolean {
        if (name.isBlank() || name == activeGroup) {
            return true
        }
        nodeDelays.clear()
        return sync(restoreSaved = true, groupOverride = name)
    }

    /** 手动切节点，并落盘（下次启动内核自动恢复）。 */
    suspend fun select(node: String): Boolean = withContext(Dispatchers.IO) {
        if (node.isBlank()) {
            return@withContext false
        }
        val payload = JSONObject().put("name", node).toString()
        val ok = runCatching {
            client.newCall(
                Request.Builder()
                    .url(baseUrl() + "/proxies/" + encode(activeGroup))
                    .authorized()
                    .put(payload.toRequestBody("application/json; charset=utf-8".toMediaType()))
                    .build(),
            ).execute().use { it.isSuccessful }
        }.getOrDefault(false)
        if (ok) {
            selectedProxy = node
            WatchPrefs.mihomoSelectedNode = node
            // 切换节点后旧的 HTTP/2 隧道还挂在原来那条出站线路上，必须清掉连接池，
            // 否则「切了节点但流量还走旧节点」。
            WatchLocalProxy.invalidateCache()
            runCatching { ceui.lisa.activities.Shaft.evictImageConnections() }
            runCatching { ceui.pixiv.api.Client.evictConnections() }
        }
        ok
    }

    /** 并发测所有节点延迟；结果落到 [nodeDelays]。 */
    suspend fun testAllDelays() = withContext(Dispatchers.IO) {
        if (testingDelays) {
            return@withContext
        }
        val nodes = availableNodes
        if (nodes.isEmpty()) {
            return@withContext
        }
        testingDelays = true
        nodeDelays.clear()
        try {
            val results = coroutineScope {
                nodes.map { node ->
                    async {
                        val url = baseUrl() + "/proxies/" + encode(node) + "/delay?timeout=5000&url=" + encode(DELAY_TEST_URL)
                        val delay = runCatching {
                            client.newCall(Request.Builder().url(url).authorized().build())
                                .execute()
                                .use { response ->
                                    if (response.isSuccessful) {
                                        JSONObject(response.body?.string().orEmpty()).optInt("delay", -1)
                                    } else {
                                        -1
                                    }
                                }
                        }.getOrDefault(-1)
                        node to delay
                    }
                }.awaitAll()
            }
            nodeDelays.putAll(results.toMap())
        } finally {
            testingDelays = false
        }
    }

    /** 内核换了配置/停了内核，状态一并丢掉。 */
    fun reset() {
        groups = emptyList()
        availableNodes = emptyList()
        selectedProxy = ""
        nodeDelays.clear()
        activeGroup = "PROXY"
    }
}
