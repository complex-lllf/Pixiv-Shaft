package ceui.pixiv.wearos

import java.net.InetSocketAddress
import java.net.Proxy
import okhttp3.OkHttpClient

/**
 * 应用内网络代理（本地代理）。
 *
 * <p>手表上没有系统级代理设置入口，而 App 的图片/接口全走 OkHttp 栈（Retrofit + Glide），
 * 所以这里把「代理地址」直接接到 OkHttp 上：开启后所有请求走 `host:port`，
 * 典型用法是手表本机跑一份 mihomo（`127.0.0.1:7890`），或者指向同一局域网里的手机/电脑。
 *
 * <p>开启时代理会接管 DNS 与 TLS，因此**直连（Cronet）模式必须让位** —— 见
 * [Client]/[Retro] 里的 `applyDirectConnect`，代理开着时会直接跳过 Cronet 安装。
 */
object WatchLocalProxy {

    /** 解析后的代理；未开启或地址非法时为 null。 */
    @JvmStatic
    fun proxyOrNull(): Proxy? {
        if (!WatchPrefs.localProxyEnabled) {
            return null
        }
        val parsed = parse(WatchPrefs.localProxyAddress) ?: return null
        // 代理端口没人监听（通常是内核没跑）时不要挂代理，否则所有请求都会撞
        // 「Failed to connect to 127.0.0.1:7890」，界面看起来像整个 App 坏了。
        // 但**不要**把开关关掉：否则内核一起来，用户还得手动再开一次。
        val listening = isListening(parsed.first, parsed.second)
        WatchDiag.log("proxyOrNull enabled=true addr=${parsed.first}:${parsed.second} listening=$listening")
        android.util.Log.i(
            "WatchProxy",
            "proxy check enabled=${WatchPrefs.localProxyEnabled} addr=${parsed.first}:${parsed.second} listening=$listening",
        )
        if (!listening) {
            return null
        }
        return Proxy(Proxy.Type.HTTP, InetSocketAddress(parsed.first, parsed.second))
    }

    private fun isListening(host: String, port: Int): Boolean =
        probeOnce(host, port, 150) || probeOnce(host, port, 350)

    private fun probeOnce(host: String, port: Int, timeoutMs: Int): Boolean = runCatching {
        java.net.Socket().use { socket ->
            socket.connect(InetSocketAddress(host, port), timeoutMs)
            true
        }
    }.getOrDefault(false)

    /** 是否应该用代理（给 Java 侧的直连开关判断用）。 */
    @JvmStatic
    fun isActive(): Boolean = proxyOrNull() != null

    /** 把代理挂到 OkHttp 上；不开启时什么都不做。 */
    @JvmStatic
    fun applyTo(builder: OkHttpClient.Builder) {
        val proxy = proxyOrNull() ?: return
        builder.proxy(proxy)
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
}
