package ceui.pixiv.wearos

import android.content.Context
import android.net.Uri
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * 内置 mihomo 内核。
 *
 * <p>`libmihomo.so` 通过 jniLibs 打进 APK（arm64-v8a + armeabi-v7a），运行时优先用
 * `nativeLibraryDir` 里解出来的那份；如果 APK 配置成不抽取 .so，就从自己的 APK 里读出来
 * 落到 `filesDir` 再 `chmod 755`（app 私有目录允许执行）。
 *
 * <p>配置只从**文件选择器**导入：读到的 YAML 落成 `filesDir/mihomo/config.yaml`，
 * 缺 `mixed-port` 时补一段（7890），然后按这个端口把 App 的代理指回 `127.0.0.1`。
 */
object WatchMihomo {

    const val DEFAULT_PORT = 7890
    const val DEFAULT_CONTROLLER_PORT = 9090
    private const val BINARY_NAME = "libmihomo.so"
    private const val STARTUP_TIMEOUT_MS = 12_000L

    @Volatile
    private var process: Process? = null

    @Volatile
    var activePort: Int = DEFAULT_PORT
        private set

    /** 内核 RESTful 控制口（`external-controller`），节点列表/切换/测速都打这里。 */
    @Volatile
    var controllerPort: Int = DEFAULT_CONTROLLER_PORT
        private set

    /** 用户 YAML 里如果写了 `secret`，请求控制口要带 Bearer。 */
    @Volatile
    var controllerSecret: String = ""
        private set

    fun homeDir(context: Context): File = File(context.filesDir, "mihomo").apply { mkdirs() }

    fun configFile(context: Context): File = File(homeDir(context), "config.yaml")

    fun isRunning(): Boolean = isAlive(process)

    /** 配置是否已导入（有 `config.yaml` 且有内容）。 */
    fun hasConfig(context: Context): Boolean =
        configFile(context).let { it.isFile && it.length() > 0L }

    /**
     * 从文件选择器拿到的 YAML 落盘。
     *
     * @return 解析/注入后的混合端口
     */
    suspend fun importConfig(context: Context, uri: Uri): Result<Int> = withContext(Dispatchers.IO) {
        runCatching {
            val raw = context.contentResolver.openInputStream(uri)?.use { input ->
                input.readBytes().toString(Charsets.UTF_8)
            } ?: error("无法读取所选文件")
            if (raw.isBlank()) {
                error("文件是空的")
            }
            val port = detectPort(raw)
            val patched = injectPort(raw, port)
            configFile(context).writeText(patched, Charsets.UTF_8)
            activePort = port
            readControllerConfig(patched)
            port
        }
    }

    /** 启动内核；返回实际监听端口。 */
    suspend fun start(context: Context): Result<Int> = withContext(Dispatchers.IO) {
        runCatching {
            if (isRunning()) {
                return@runCatching activePort
            }
            val config = configFile(context)
            require(config.isFile && config.length() > 0L) { "还没有导入 YAML 配置" }
            val binary = resolveBinary(context) ?: error("安装包里没有 mihomo 内核")
            binary.setExecutable(true, false)

            val port = detectPort(config.readText(Charsets.UTF_8))
            readControllerConfig(config.readText(Charsets.UTF_8))
            val dir = homeDir(context)
            val started = ProcessBuilder(
                binary.absolutePath,
                "-d", dir.absolutePath,
                "-f", config.absolutePath,
            )
                .redirectErrorStream(true)
                .start()

            // 内核会把日志打到 stdout，读掉它，避免管道写满卡死（也方便排障）。
            Thread {
                runCatching {
                    started.inputStream.bufferedReader().forEachLine { line ->
                        if (line.contains("error", ignoreCase = true)) {
                            android.util.Log.w("WatchMihomo", line)
                        }
                    }
                }
            }.apply { isDaemon = true }.start()

            process = started
            activePort = port

            if (!waitForPort(port)) {
                stop()
                error("内核没有在 ${STARTUP_TIMEOUT_MS / 1000}s 内监听 127.0.0.1:$port")
            }
            port
        }
    }

    /**
     * 停内核。
     *
     * <p>只用 API 1 就有、且不会阻塞调用线程的 [Process.destroy]：
     * `waitFor(timeout, unit)` / `destroyForcibly()` 都是 API 26，minSdk 25 上会被 lint 判 NewApi
     * （这个仓库把 NewApi 设成 fatal，release 直接编不过）。
     */
    fun stop() {
        val target = process
        process = null
        runCatching { target?.destroy() }
    }

    // ── 内部 ────────────────────────────────────────────────────────────

    private fun detectPort(yaml: String): Int =
        Regex("(?m)^\\s*mixed-port\\s*:\\s*(\\d+)")
            .find(yaml)
            ?.groupValues
            ?.getOrNull(1)
            ?.toIntOrNull()
            ?: DEFAULT_PORT

    /**
     * 读取内核控制口配置。
     *
     * <p>`external-controller` 支持 `127.0.0.1:9090` / `:9090` 两种写法；没写就用默认 9090
     * （[injectPort] 会补上）。
     */
    private fun readControllerConfig(yaml: String) {
        val port = Regex("(?m)^\\s*external-controller\\s*:\\s*[\"']?[^\\s\"':]*:(\\d+)")
            .find(yaml)
            ?.groupValues
            ?.getOrNull(1)
            ?.toIntOrNull()
            ?.takeIf { it in 1..65535 }
            ?: DEFAULT_CONTROLLER_PORT
        val secret = Regex("(?m)^\\s*secret\\s*:\\s*[\"']?([^\\s\"']+)")
            .find(yaml)
            ?.groupValues
            ?.getOrNull(1)
            .orEmpty()
        controllerPort = port
        controllerSecret = secret
    }

    private fun injectPort(yaml: String, port: Int): String {
        val body = if (Regex("(?m)^\\s*mixed-port\\s*:").containsMatchIn(yaml)) {
            yaml
        } else {
            yaml.trimEnd('\n') + "\nmixed-port: " + port + "\n"
        }
        // 节点列表/切换/测速全靠控制口，用户 YAML 里没有就补一段（手机端 Clash 配置通常有）。
        val withController = if (Regex("(?m)^\\s*external-controller\\s*:").containsMatchIn(body)) {
            body
        } else {
            body.trimEnd('\n') + "\nexternal-controller: 127.0.0.1:" + DEFAULT_CONTROLLER_PORT + "\n"
        }
        val withLan = if (Regex("(?m)^\\s*allow-lan\\s*:").containsMatchIn(withController)) {
            withController
        } else {
            withController.trimEnd('\n') + "\nallow-lan: false\n"
        }
        val withLog = if (Regex("(?m)^\\s*log-level\\s*:").containsMatchIn(withLan)) {
            withLan
        } else {
            withLan.trimEnd('\n') + "\nlog-level: warning\n"
        }
        return withLog
    }

    /**
     * 找到可执行的内核文件：先看 `nativeLibraryDir`，没有就从自己的 APK 里抽出来。
     */
    private fun resolveBinary(context: Context): File? {
        val native = File(context.applicationInfo.nativeLibraryDir, BINARY_NAME)
        if (native.isFile && native.length() > 0L) {
            return native
        }
        val extracted = File(homeDir(context), "mihomo")
        if (extracted.isFile && extracted.length() > 0L) {
            return extracted
        }
        return runCatching {
            val abi = android.os.Build.SUPPORTED_ABIS.firstOrNull { it.contains("arm") } ?: "arm64-v8a"
            context.applicationInfo.sourceDir?.let { apkPath ->
                java.util.zip.ZipFile(apkPath).use { zip ->
                    val entry = zip.getEntry("lib/$abi/$BINARY_NAME")
                        ?: zip.entries().asSequence().firstOrNull {
                            it.name.endsWith("/$BINARY_NAME")
                        }
                        ?: return@runCatching null
                    zip.getInputStream(entry).use { input ->
                        extracted.outputStream().use { output -> input.copyTo(output) }
                    }
                }
            }
            extracted.takeIf { it.isFile && it.length() > 0L }
        }.getOrNull()
    }

    /**
     * `Process.isAlive` 是 API 26 才有的方法，本仓 minSdk 25；`exitValue()` 抛异常就代表还活着。
     */
    private fun isAlive(target: Process?): Boolean {
        if (target == null) {
            return false
        }
        return runCatching { target.exitValue() }.isFailure
    }

    private fun waitForPort(port: Int): Boolean {
        val deadline = System.currentTimeMillis() + STARTUP_TIMEOUT_MS
        while (System.currentTimeMillis() < deadline) {
            if (!isAlive(process)) {
                return false
            }
            val ok = runCatching {
                java.net.Socket().use { socket ->
                    socket.connect(java.net.InetSocketAddress("127.0.0.1", port), 250)
                    true
                }
            }.getOrDefault(false)
            if (ok) {
                return true
            }
            Thread.sleep(200)
        }
        return false
    }
}
