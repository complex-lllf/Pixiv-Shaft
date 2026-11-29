package ceui.pixiv.wearos

import java.io.IOException
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.ProxySelector
import java.net.Socket
import java.net.SocketAddress
import java.net.URI

/**
 * 应用内网络代理（本地代理）。
 *
 * <p>手表上没有系统级代理设置入口，而 App 的图片/接口全走 OkHttp 栈（Retrofit + Glide），
 * 所以这里把「代理地址」接到 OkHttp 上：开启后所有请求走 `host:port`，典型用法是手表本机跑一份
 * mihomo（`127.0.0.1:7890`），或者指向同一局域网里的手机/电脑。
 *
 * <p><b>为什么用 [ProxySelector] 而不是 `builder.proxy(...)`</b>：
 * `builder.proxy` 在**构建 client 的那一刻**就把路由写死了，而 OkHttp client 在 App 里是懒加载
 * 单例（进程不重启就不重建）。内核从 spawn 到监听 7890 要 300~600ms，这段时间里任何一次 client
 * 构建都会把「直连」烧进单例，之后即使内核就绪也不会再走代理 —— 实测就是这样：内核在跑，
 * mihomo 的 `/connections` 一条都没有。
 * 而 `ProxySelector.select()` 是**每次 Call 做路由规划时**才调用，所以同一个 client 可以在运行时
 * 在「直连」和「本地代理」之间切换，不需要重建任何单例。
 */
object WatchLocalProxy {

    /** 端口探测缓存：避免每个图片请求都做一次 TCP 探测。 */
    private const val PROBE_CACHE_TTL_MS = 1_500L

    @Volatile
    private var cachedListening: Boolean = false

    @Volatile
    private var lastProbeMs: Long = 0L

    @Volatile
    private var lastProbedKey: String = ""

    /** 内核启停 / 地址变更时调用，让下一次请求立刻按新状态路由。 */
    @JvmStatic
    fun invalidateCache() {
        lastProbeMs = 0L
        lastProbedKey = ""
    }

    /** 解析后的代理；未开启、地址非法或端口没人监听时为 null。 */
    @JvmStatic
    fun proxyOrNull(): Proxy? {
        if (!WatchPrefs.localProxyEnabled) {
            return null
        }
        val parsed = parse(WatchPrefs.localProxyAddress) ?: return null
        val host = parsed.first
        val port = parsed.second

        // 内置内核已经在跑（isRunning 内部包含探活/接管状态）时直接信任，省掉一次 socket 连接。
        val builtInReady = runCatching {
            WatchMihomo.isRunning() && (host == "127.0.0.1" || host == "localhost")
        }.getOrDefault(false)
        val alive = builtInReady || isListeningThrottled(host, port)
        if (!alive) {
            return null
        }
        return Proxy(Proxy.Type.HTTP, InetSocketAddress(host, port))
    }

    /** 代理**开关**（不看端口探活），给 Java 侧判断「要不要装 Cronet」用。 */
    @JvmStatic
    fun isEnabledPref(): Boolean = WatchPrefs.localProxyEnabled

    /** 是否应该用代理（给 Java 侧的直连开关判断用）。 */
    @JvmStatic
    fun isActive(): Boolean = proxyOrNull() != null

    /**
     * 挂到 OkHttp 上：用动态 [selector]，**不**用 `builder.proxy(...)`。
     * 同一个 client 因此可以在运行时切换直连 / 代理。
     */
    @JvmStatic
    fun applyTo(builder: okhttp3.OkHttpClient.Builder) {
        builder.proxySelector(selector)
    }

    /** 给 OkHttp 用的动态选择器：每次 Call 规划路由时都会问一次。 */
    private val selector: ProxySelector = object : ProxySelector() {
        override fun select(uri: URI?): List<Proxy> {
            val proxy = proxyOrNull()
            return if (proxy != null) listOf(proxy) else listOf(Proxy.NO_PROXY)
        }

        override fun connectFailed(uri: URI?, sa: SocketAddress?, ioe: IOException?) {
            // 代理连接失败：立刻作废缓存，下一次请求重新判断（内核可能刚退出）。
            invalidateCache()
        }
    }

    /** `host:port` → (host, port)；端口缺省 7890（Clash/mihomo 默认混合端口）。 */
    @JvmStatic
    fun parse(address: String?): Pair<String, Int>? {
        val raw = address?.trim().orEmpty()
        if (raw.isEmpty()) {
            return null
        }
        val withoutScheme = raw
            .removePrefix("http://")
            .removePrefix("https://")
            .removePrefix("socks5://")
            .removePrefix("socks://")
            .trimEnd('/')
        val parts = withoutScheme.split(':')
        val host = parts.getOrNull(0)?.trim().orEmpty()
        if (host.isEmpty()) {
            return null
        }
        val port = parts.getOrNull(1)?.trim()?.toIntOrNull() ?: 7890
        if (port !in 1..65535) {
            return null
        }
        return host to port
    }

    private fun isListeningThrottled(host: String, port: Int): Boolean {
        val key = host + ":" + port
        val now = System.currentTimeMillis()
        if (key == lastProbedKey && now - lastProbeMs < PROBE_CACHE_TTL_MS) {
            return cachedListening
        }
        val ok = probeOnce(host, port, 200) || probeOnce(host, port, 400)
        lastProbedKey = key
        lastProbeMs = System.currentTimeMillis()
        cachedListening = ok
        return ok
    }

    private fun probeOnce(host: String, port: Int, timeoutMs: Int): Boolean = runCatching {
        Socket().use { socket ->
            socket.connect(InetSocketAddress(host, port), timeoutMs)
            true
        }
    }.getOrDefault(false)
}
