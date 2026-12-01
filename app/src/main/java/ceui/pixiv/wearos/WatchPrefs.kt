package ceui.pixiv.wearos

import ceui.lisa.utils.GlideUtil
import ceui.pixiv.api.model.Illust
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import com.tencent.mmkv.MMKV

/**
 * 手表端自己的偏好存储（MMKV，跟会话用同一个库）。
 *
 * <p>只放**手表 UI 自己的**开关，不碰手机端 `Settings` 那套 SharedPreferences schema：
 * 那边字段多、带版本迁移，手表端加字段只会让两套配置互相踩。
 */
object WatchPrefs {

    private const val KEY_THUMB_LARGE = "watch_thumb_large"
    private const val KEY_HIDE_R18 = "watch_hide_r18"
    private const val KEY_SEARCH_HISTORY = "watch_search_history"
    private const val KEY_PROXY_ENABLED = "watch_local_proxy_enabled"
    private const val KEY_PROXY_ADDRESS = "watch_local_proxy_address"
    private const val KEY_MIHOMO_SELECTED_NODE = "watch_mihomo_selected_node"
    private const val KEY_MIHOMO_CONFIG_SOURCE = "watch_mihomo_config_source"
    private const val KEY_MIHOMO_SUB_URL = "watch_mihomo_sub_url"
    private const val KEY_MIHOMO_PROFILES = "watch_mihomo_profiles_json"
    private const val KEY_MIHOMO_ACTIVE_ID = "watch_mihomo_active_profile_id"
    private const val KEY_VIEWER_CROWN_ZOOM = "watch_viewer_crown_zoom"
    private const val KEY_BROWSE_HISTORY = "watch_browse_history_json"
    private const val KEY_MUTED_TAGS = "watch_muted_tags"
    private const val MAX_HISTORY = 8
    private const val MAX_BROWSE_HISTORY = 100
    private val gson = Gson()

    private val store: MMKV get() = MMKV.defaultMMKV()

    /** 列表缩略图用 large 而不是 medium（流量换清晰度） */
    var useLargeThumbnail: Boolean
        get() = runCatching { store.decodeBool(KEY_THUMB_LARGE, false) }.getOrDefault(false)
        set(value) {
            runCatching { store.encode(KEY_THUMB_LARGE, value) }
        }

    /** 列表里隐藏 R-18 作品（客户端过滤，服务端给什么就过滤什么） */
    var hideR18: Boolean
        get() = runCatching { store.decodeBool(KEY_HIDE_R18, true) }.getOrDefault(true)
        set(value) {
            runCatching { store.encode(KEY_HIDE_R18, value) }
        }

    /** 应用内网络代理总开关：开启后所有请求走 [proxyAddress]（host:port）。 */
    var localProxyEnabled: Boolean
        get() = runCatching { store.decodeBool(KEY_PROXY_ENABLED, false) }.getOrDefault(false)
        set(value) {
            runCatching { store.encode(KEY_PROXY_ENABLED, value) }
        }

    /** 代理地址，形如 `127.0.0.1:7890`（也支持局域网里的手机/电脑）。 */
    var localProxyAddress: String
        get() = runCatching { store.decodeString(KEY_PROXY_ADDRESS, "") }.getOrNull().orEmpty()
        set(value) {
            runCatching { store.encode(KEY_PROXY_ADDRESS, value.trim()) }
        }

    /** 上次手动选中的代理节点名（重启内核后据此恢复，见 [MihomoNodes]）。 */
    var mihomoSelectedNode: String
        get() = runCatching { store.decodeString(KEY_MIHOMO_SELECTED_NODE, "") }.getOrNull().orEmpty()
        set(value) {
            runCatching { store.encode(KEY_MIHOMO_SELECTED_NODE, value.trim()) }
        }




    /** 上次在节点页选中的策略组，重新进入时还停在这个组。 */
    var mihomoLastGroup: String
        get() = runCatching { store.decodeString("watch_mihomo_last_group", "") }.getOrNull().orEmpty()
        set(value) {
            runCatching { store.encode("watch_mihomo_last_group", value) }
        }

    /** 订阅 YAML 里 `proxy-groups` 的组名（按顺序，换行分隔）：节点页优先用这些组。 */
    var mihomoGroups: String
        get() = runCatching { store.decodeString("watch_mihomo_groups", "") }.getOrNull().orEmpty()
        set(value) {
            runCatching { store.encode("watch_mihomo_groups", value) }
        }

    /** 内核控制口（App 重启后要还能读回，见 WatchMihomo 的 adopted 探测）。 */
    var mihomoControllerPort: Int
        get() = runCatching { store.decodeInt("watch_mihomo_ctrl_port", 9090) }.getOrDefault(9090)
        set(value) {
            runCatching { store.encode("watch_mihomo_ctrl_port", value) }
        }

    /** 控制口 secret（机场 YAML 里可能带）。 */
    var mihomoControllerSecret: String
        get() = runCatching { store.decodeString("watch_mihomo_ctrl_secret", "") }.getOrNull().orEmpty()
        set(value) {
            runCatching { store.encode("watch_mihomo_ctrl_secret", value) }
        }

    /** 上次导入的配置文件文件名（设置页显示用）。 */
    var mihomoConfigSource: String
        get() = runCatching { store.decodeString(KEY_MIHOMO_CONFIG_SOURCE, "") }.getOrNull().orEmpty()
        set(value) {
            runCatching { store.encode(KEY_MIHOMO_CONFIG_SOURCE, value.trim()) }
        }

    /** mihomo 订阅链接（保存后支持在设置页一键更新订阅）。 */
    var mihomoSubUrl: String
        get() = runCatching { store.decodeString(KEY_MIHOMO_SUB_URL, "") }.getOrNull().orEmpty()
        set(value) {
            runCatching { store.encode(KEY_MIHOMO_SUB_URL, value.trim()) }
        }

    /** 看图器旋转表冠行为：false = 翻页（默认），true = 缩放。 */
    var viewerCrownZoom: Boolean
        get() = runCatching { store.decodeBool(KEY_VIEWER_CROWN_ZOOM, false) }.getOrDefault(false)
        set(value) {
            runCatching { store.encode(KEY_VIEWER_CROWN_ZOOM, value) }
        }

    fun searchHistory(): List<String> =
        runCatching { store.decodeString(KEY_SEARCH_HISTORY, "") }
            .getOrNull()
            .orEmpty()
            .split('\n')
            .filter { it.isNotBlank() }

    fun rememberSearch(word: String) {
        val trimmed = word.trim()
        if (trimmed.isEmpty()) {
            return
        }
        val next = (listOf(trimmed) + searchHistory().filter { it != trimmed }).take(MAX_HISTORY)
        runCatching { store.encode(KEY_SEARCH_HISTORY, next.joinToString("\n")) }
    }

    fun clearSearchHistory() {
        runCatching { store.encode(KEY_SEARCH_HISTORY, "") }
    }

    /** 列表卡片 / 看图页取图地址：按画质偏好选 medium / large。 */
    fun thumbUrl(illust: Illust): Any =
        if (useLargeThumbnail) GlideUtil.getLargeImage(illust, 0) else GlideUtil.getMediumImg(illust)

    /** 是否应该把这条作品从列表里过滤掉（目前只有 R-18 一条规则）。 */
    fun shouldHide(illust: Illust): Boolean = hideR18 && illust.isR18File()


    /** 统一配置列表 JSON（包含在线订阅与本地 YAML 配置文件） */
    var mihomoProfilesJson: String
        get() = runCatching { store.decodeString(KEY_MIHOMO_PROFILES, "[]") }.getOrNull().orEmpty().ifEmpty { "[]" }
        set(value) {
            runCatching { store.encode(KEY_MIHOMO_PROFILES, value) }
        }

    /** 当前激活的配置 ID */
    var mihomoActiveProfileId: String
        get() = runCatching { store.decodeString(KEY_MIHOMO_ACTIVE_ID, "") }.getOrNull().orEmpty()
        set(value) {
            runCatching { store.encode(KEY_MIHOMO_ACTIVE_ID, value.trim()) }
        }


    /** 屏蔽标签列表（换行分隔） */
    fun mutedTags(): List<String> =
        runCatching { store.decodeString(KEY_MUTED_TAGS, "") }
            .getOrNull()
            .orEmpty()
            .split('\n')
            .map { it.trim() }
            .filter { it.isNotEmpty() }

    fun addMutedTag(tag: String): List<String> {
        val t = tag.trim()
        val cur = mutedTags()
        if (t.isEmpty() || cur.any { it.equals(t, ignoreCase = true) }) return cur
        val next = listOf(t) + cur
        runCatching { store.encode(KEY_MUTED_TAGS, next.joinToString("\n")) }
        return next
    }

    fun removeMutedTag(tag: String): List<String> {
        val next = mutedTags().filterNot { it.equals(tag, ignoreCase = true) }
        runCatching { store.encode(KEY_MUTED_TAGS, next.joinToString("\n")) }
        return next
    }

    /** 浏览历史（最近 100 条 Illust JSON） */
    fun browseHistory(): List<Illust> = runCatching {
        val raw = store.decodeString(KEY_BROWSE_HISTORY, "[]").orEmpty().ifEmpty { "[]" }
        val type = object : TypeToken<List<Illust>>() {}.type
        gson.fromJson<List<Illust>>(raw, type).orEmpty()
    }.getOrDefault(emptyList())

    fun recordBrowseHistory(illust: Illust) {
        if (illust.id <= 0L) return
        runCatching {
            val next = (listOf(illust) + browseHistory().filterNot { it.id == illust.id })
                .take(MAX_BROWSE_HISTORY)
            store.encode(KEY_BROWSE_HISTORY, gson.toJson(next))
        }
    }

    fun clearBrowseHistory() {
        runCatching { store.encode(KEY_BROWSE_HISTORY, "[]") }
    }
}
