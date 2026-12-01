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

    /**
     * 内核 RESTful 控制口（`external-controller`），节点列表/切换/测速都打这里。
     *
     * <p>存在 MMKV 而不是内存字段：启动内核后 App 会重启（代理要在新进程生效），
     * 重启后进程句柄没了，但内核还在跑 —— 得靠持久化的端口/secret 把它「认」回来。
     */
    var controllerPort: Int
        get() = WatchPrefs.mihomoControllerPort
        set(value) {
            WatchPrefs.mihomoControllerPort = value
        }

    /** 用户 YAML 里如果写了 `secret`，请求控制口要带 Bearer。 */
    var controllerSecret: String
        get() = WatchPrefs.mihomoControllerSecret
        set(value) {
            WatchPrefs.mihomoControllerSecret = value
        }

    /** 内核是否在跑（含「App 重启后子进程仍在」的情况，见 [refreshRunningState]）。 */
    @Volatile
    private var adoptedRunning = false

    /** 由 UI 在 IO 线程调用：主动探测一次内核是否还活着。 */
    suspend fun refreshRunningState() {
        adoptedRunning = withContext(Dispatchers.IO) {
            isAlive(process) || controllerAlive()
        }
    }

    private fun controllerAlive(): Boolean =
        portAlive(controllerPort) || portAlive(activePort)

    private fun portAlive(port: Int): Boolean = runCatching {
        java.net.Socket().use { socket ->
            socket.connect(java.net.InetSocketAddress("127.0.0.1", port), 400)
            true
        }
    }.getOrDefault(false)

    fun homeDir(context: Context): File = File(context.filesDir, "mihomo").apply { mkdirs() }

    fun configFile(context: Context): File = File(homeDir(context), "config.yaml")

    /**
     * 把随包的 geodata 复制到工作目录。
     *
     * <p>mihomo 启动时如果 `-d` 里没有地理库，会**联网下载**（此时还没有代理通路），
     * 内核就一直卡在初始化、不会监听端口 —— 实测就是这样：手跑内核时日志停在
     * `Can't find MMDB, start download`，App 里则表现为「12 秒没监听」。
     * 所以把 geoip.metadb / geosite.dat 打进 assets，首次启动拷过去（一次，约 13MB）。
     */
    private fun ensureGeoData(context: Context, dir: File) {
        listOf("Country.mmdb", "geosite.dat").forEach { name ->
            val target = File(dir, name)
            if (target.isFile && target.length() > 0L) {
                return@forEach
            }
            runCatching {
                context.assets.open("mihomo/" + name).use { input ->
                    target.outputStream().use { output -> input.copyTo(output) }
                }
                android.util.Log.i("WatchMihomo", "geodata copied: $name " + target.length() + " bytes")
            }.onFailure {
                android.util.Log.w("WatchMihomo", "geodata $name missing in assets: " + it.message)
            }
        }
    }

    fun isRunning(): Boolean = isAlive(process) || adoptedRunning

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
            applyConfigText(context, raw, "所选文件")
        }
    }

    /**
     * 从**手表本地文件**导入（见 [ceui.pixiv.wearos.ui.FilePickerScreen]）。
     *
     * <p>Wear OS 上没有 DocumentsUI（`ACTION_OPEN_DOCUMENT` 只落到
     * `com.google.android.wearable.frameworkpackagestubs` 的空壳，选不了任何文件），
     * 所以必须自己扫目录 + 读路径；读 `/sdcard` 需要「所有文件访问」权限。
     */
    suspend fun importFromFile(context: Context, file: File): Result<Int> = withContext(Dispatchers.IO) {
        runCatching {
            require(file.isFile) { "文件不存在：" + file.name }
            val raw = file.readText(Charsets.UTF_8)
            val port = applyConfigText(context, raw, file.name)
            WatchPrefs.mihomoConfigSource = file.name
            port
        }
    }

    /** 从订阅链接拉取 YAML 配置并落盘。 */
    suspend fun importFromUrl(context: Context, url: String): Result<Int> = withContext(Dispatchers.IO) {
        runCatching {
            val cleanUrl = url.trim()
            require(cleanUrl.startsWith("http://") || cleanUrl.startsWith("https://")) {
                "订阅链接需以 http:// 或 https:// 开头"
            }
            val client = okhttp3.OkHttpClient.Builder()
                .connectTimeout(12, java.util.concurrent.TimeUnit.SECONDS)
                .readTimeout(20, java.util.concurrent.TimeUnit.SECONDS)
                .followRedirects(true)
                .build()
            val req = okhttp3.Request.Builder()
                .url(cleanUrl)
                .header("User-Agent", "ClashMeta/1.18.0 mihomo")
                .build()
            val raw = client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) {
                    error("HTTP " + resp.code)
                }
                resp.body?.string().orEmpty()
            }
            val port = applyConfigText(context, raw, "订阅配置")
            val hostLabel = runCatching { java.net.URI(cleanUrl).host.orEmpty() }.getOrDefault("")
            WatchPrefs.mihomoSubUrl = cleanUrl
            WatchPrefs.mihomoConfigSource = if (hostLabel.isNotEmpty()) "订阅($hostLabel)" else "在线订阅"
            port
        }
    }

    /**
     * 解析 + 补全 + 落盘，返回内核实际使用的 HTTP 端口。
     */
    private fun applyConfigText(context: Context, raw: String, label: String): Int {
        if (raw.isBlank()) {
            error(label + " 是空的")
        }
        val port = detectPort(raw)
        val patched = injectPort(raw, port)
        configFile(context).writeText(patched, Charsets.UTF_8)
        activePort = port
        readControllerConfig(patched)
        WatchPrefs.mihomoGroups = parseGroupNames(patched).joinToString("\n")
        return port
    }

    /** 是否已经拿到「所有文件访问」权限（API 30 以下默认可以直读 `/sdcard`）。 */
    fun hasAllFilesAccess(): Boolean =
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.R) {
            android.os.Environment.isExternalStorageManager()
        } else {
            true
        }

    /** 打开系统里的「所有文件访问」授权页；拿不到就返回 null（用 adb 兜底授权）。 */
    fun allFilesAccessIntent(context: Context): android.content.Intent? =
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.R) {
            runCatching {
                android.content.Intent(
                    android.provider.Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                    android.net.Uri.parse("package:" + context.packageName),
                )
            }.getOrNull()
        } else {
            null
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

            val configText = config.readText(Charsets.UTF_8)
            val port = detectPort(configText)
            readControllerConfig(configText)
            val dir = homeDir(context)
            android.util.Log.i(
                "WatchMihomo",
                "start bin=${binary.absolutePath} port=$port ctrl=$controllerPort " +
                    "secret=${if (controllerSecret.isEmpty()) "none" else "set"} cfg=${config.absolutePath} " +
                    "size=${configText.length}",
            )
            ensureGeoData(context, dir)
            val tmpDir = File(context.cacheDir, "mihomo_tmp").apply { mkdirs() }
            // 关键：stdout/stderr 定向到**文件**，不要用管道。
            // 启动内核后 App 会重启（代理要新进程才生效），管道读端一死，内核再打日志就是 EPIPE/SIGPIPE
            // —— Go 在往 stdout 写失败时会直接退出，表现为「内核莫名其妙没了」。
            //
            // 注意 `ProcessBuilder.redirectOutput/Redirect.appendTo` 是 API 26，本仓 minSdk 25 且
            // NewApi 是 fatal，所以改用 sh 的重定向（`exec` 让 pid 直接是被执行的内核，destroy 仍有效）。
            val coreLog = File(dir, "core.log")
            runCatching { coreLog.writeText("") }
            val cmd = "exec " + shellQuote(binary.absolutePath) +
                " -d " + shellQuote(dir.absolutePath) +
                " -f " + shellQuote(config.absolutePath) +
                " >> " + shellQuote(coreLog.absolutePath) + " 2>&1"
            val started = ProcessBuilder("/system/bin/sh", "-c", cmd)
                .apply {
                    // Go 运行时在 Android 上没有 /tmp；Android 也不给 App 设 HOME。
                    environment()["HOME"] = dir.absolutePath
                    environment()["TMPDIR"] = tmpDir.absolutePath
                    environment()["SAFE_PATHS"] = dir.absolutePath
                    environment()["SSL_CERT_DIR"] = "/system/etc/security/cacerts"
                }
                .start()

            android.util.Log.i("WatchMihomo", "core log -> " + coreLog.absolutePath)

            process = started
            activePort = port
            adoptedRunning = true

            if (!waitForPort(port)) {
                val exitCode = runCatching { started.exitValue() }.getOrNull()
                android.util.Log.e(
                    "WatchMihomo",
                    "core did not listen on $port, exitCode=$exitCode alive=${isAlive(started)}",
                )
                stop()
                val lastLines = tailCoreLog(coreLog, 4)
                error(
                    "内核没起来（退出码 " + (exitCode?.toString() ?: "存活") + "，端口 " + port +
                        "）：" + lastLines.ifEmpty { "内核没有任何输出" },
                )
            }
            // 不需要重建任何 OkHttp client：代理是挂在 ProxySelector 上的动态决策，
            // 这里只要让缓存立刻失效，下一次请求就会走本地代理。
            WatchLocalProxy.invalidateCache()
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
        adoptedRunning = false
        runCatching { target?.destroy() }
        killAdoptedCores()
    }


    /**
     * 杀掉「App 重启后遗留」的内核进程。
     *
     * <p>启动内核后 App 会重启一次（代理要新进程才生效），重启后就没有 `Process` 句柄了；
     * 用户在设置页点「停止」时得真能停掉。这里扫 `/proc`：只处理 **本 uid**、
     * `cmdline` 里带 `libmihomo.so` 的进程，用 [android.os.Process.killProcess] 发信号
     * （同 uid 才允许，因此不需要 root）。
     */
    private fun killAdoptedCores() {
        if (isAlive(process)) {
            return
        }
        val myUid = android.os.Process.myUid()
        runCatching {
            File("/proc").listFiles()?.forEach { dir ->
                val pidText = dir.name
                if (pidText.isEmpty() || !pidText.all { it.isDigit() }) {
                    return@forEach
                }
                val cmdline = runCatching { File(dir, "cmdline").readText() }.getOrNull().orEmpty()
                if (!cmdline.contains(BINARY_NAME)) {
                    return@forEach
                }
                val status = runCatching { File(dir, "status").readText() }.getOrNull().orEmpty()
                val uidLine = status.lineSequence().firstOrNull { it.startsWith("Uid:") }.orEmpty()
                if (!uidLine.contains(myUid.toString())) {
                    return@forEach
                }
                android.util.Log.i("WatchMihomo", "killing adopted core pid=" + pidText)
                android.os.Process.killProcess(pidText.toInt())
            }
        }
    }


    /** 从 YAML 里抠出 `proxy-groups` 的组名（顺序保留）。 */
    private fun parseGroupNames(yaml: String): List<String> {
        val start = yaml.indexOf("proxy-groups:")
        if (start < 0) {
            return emptyList()
        }
        val rest = yaml.substring(start + "proxy-groups:".length)
        val section = buildString {
            for (line in rest.lineSequence()) {
                if (line.isNotBlank() && !line.first().isWhitespace() && !line.trimStart().startsWith("-")) {
                    break
                }
                append(line).append('\n')
            }
        }
        return Regex("(?m)^\\s*-\\s*name\\s*:\\s*[\"']?([^\"'\\n]+)")
            .findAll(section)
            .map { it.groupValues[1].trim() }
            .filter { it.isNotEmpty() }
            .toList()
    }



    /** 单引号包裹，供 `sh -c` 使用（路径里不会有单引号，兜底替换一下）。 */
    private fun shellQuote(value: String): String = "'" + value.replace("'", "'\\''") + "'"

    /** 取内核日志文件最后几行（用于启动失败的 toast）。 */
    private fun tailCoreLog(file: File, lines: Int): String = runCatching {
        file.readLines().filter { it.isNotBlank() }.takeLast(lines).joinToString(" | ")
    }.getOrDefault("")

    // ── 内部 ────────────────────────────────────────────────────────────

    /**
     * 内核真正对外提供 HTTP 代理的端口。
     *
     * <p>订阅 YAML 有两种写法：新一点的是 `mixed-port`，老机场常用 `port`（+ `socks-port`）。
     * 只认 `mixed-port` 的话，遇到 `port: 7890` 的配置会**再补一条 `mixed-port: 7890`**，
     * 两条绑同一个端口，内核直接报 address already in use 起不来。
     */
    private fun detectPort(yaml: String): Int {
        val mixed = Regex("(?m)^\\s*mixed-port\\s*:\\s*(\\d+)").find(yaml)?.groupValues?.getOrNull(1)
        val plain = Regex("(?m)^\\s*port\\s*:\\s*(\\d+)").find(yaml)?.groupValues?.getOrNull(1)
        return mixed?.toIntOrNull() ?: plain?.toIntOrNull() ?: DEFAULT_PORT
    }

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
        // 已经有 mixed-port 或老写法 port 就不要再加，否则两条绑同一个端口，内核起不来。
        val hasHttpPort = Regex("(?m)^\\s*mixed-port\\s*:").containsMatchIn(yaml) ||
            Regex("(?m)^\\s*port\\s*:").containsMatchIn(yaml)
        val body = if (hasHttpPort) {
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
        // 排障期强制 info：订阅里常写 log-level: silent，内核自己的报错会被整个吞掉
        // （实测启动失败时 stdout 一个字节都没有，就是这个原因）。
        val withLog = if (Regex("(?m)^\\s*log-level\\s*:").containsMatchIn(withLan)) {
            withLan.replace(Regex("(?m)^\\s*log-level\\s*:.*$"), "log-level: info")
        } else {
            withLan.trimEnd('\n') + "\nlog-level: info\n"
        }
        // 只用本地 geodata（资产里随包带），并关掉自动更新：
        // 默认行为是 -d 目录里没有 MMDB 就**联网下载**，没有代理通路时会卡在启动阶段。
        // 注意别开 geodata-mode：那会去找 16MB 的 GeoIP.dat，而默认 MMDB 模式只要
        // Country.mmdb + geosite.dat 就能让 GEOIP,CN 规则正常工作（实测这样能起来）。
        val withGeo = if (Regex("(?m)^\\s*geo-auto-update\\s*:").containsMatchIn(withLog)) {
            withLog.replace(Regex("(?m)^\\s*geo-auto-update\\s*:.*$"), "geo-auto-update: false")
        } else {
            withLog.trimEnd('\n') + "\ngeo-auto-update: false\n"
        }
        return withGeo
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

    private fun profileCacheFile(context: Context, profileId: String): File {
        val dir = File(File(context.filesDir, "mihomo"), "profiles")
        if (!dir.exists()) dir.mkdirs()
        return File(dir, "$profileId.yaml")
    }

    /** 判断某条配置的独立缓存文件是否已存在（切换时可直接复用，无需重复下载） */
    fun hasCachedProfile(context: Context, profileId: String): Boolean {
        val f = profileCacheFile(context, profileId)
        if ((!f.exists() || f.length() == 0L) && profileId == WatchPrefs.mihomoActiveProfileId) {
            val mainCfg = java.io.File(java.io.File(context.filesDir, "mihomo"), "config.yaml")
            if (mainCfg.exists() && mainCfg.length() > 0L) {
                runCatching { mainCfg.copyTo(f, overwrite = true) }
            }
        }
        return f.exists() && f.length() > 0L
    }

    /** 删除某条配置的缓存文件 */
    fun deleteCachedProfile(context: Context, profileId: String) {
        runCatching { profileCacheFile(context, profileId).delete() }
    }

    /** 直接使用本地已缓存的独立配置文件激活（无需重新下载，切换秒生效） */
    suspend fun activateCachedProfile(
        context: Context,
        profileId: String,
        displayName: String,
    ): Result<Int> = withContext(Dispatchers.IO) {
        runCatching {
            val cached = profileCacheFile(context, profileId)
            require(cached.exists() && cached.length() > 0L) { "缓存文件不存在，请先刷新" }
            val raw = cached.readText(Charsets.UTF_8)
            val port = applyConfigText(context, raw, displayName)
            WatchPrefs.mihomoActiveProfileId = profileId
            WatchPrefs.mihomoConfigSource = displayName
            port
        }
    }

    /** 将本地 YAML Uri 导入为独立缓存配置并立即激活 */
    suspend fun importLocalProfile(
        context: Context,
        uri: Uri,
        profileId: String,
        displayName: String,
    ): Result<Int> = withContext(Dispatchers.IO) {
        runCatching {
            val raw = context.contentResolver.openInputStream(uri)?.use {
                it.bufferedReader(Charsets.UTF_8).readText()
            } ?: error("无法读取所选文件")
            val port = applyConfigText(context, raw, displayName)
            profileCacheFile(context, profileId).writeText(raw, Charsets.UTF_8)
            WatchPrefs.mihomoActiveProfileId = profileId
            WatchPrefs.mihomoConfigSource = displayName
            port
        }
    }

    /** 从订阅链接拉取/刷新 YAML，写入独立缓存文件并立即激活 */
    suspend fun refreshUrlProfile(
        context: Context,
        url: String,
        profileId: String,
        displayName: String,
    ): Result<Int> = withContext(Dispatchers.IO) {
        runCatching {
            val cleanUrl = url.trim()
            require(cleanUrl.startsWith("http://") || cleanUrl.startsWith("https://")) {
                "订阅链接需以 http:// 或 https:// 开头"
            }
            val client = okhttp3.OkHttpClient.Builder()
                .connectTimeout(12, java.util.concurrent.TimeUnit.SECONDS)
                .readTimeout(20, java.util.concurrent.TimeUnit.SECONDS)
                .followRedirects(true)
                .build()
            val req = okhttp3.Request.Builder()
                .url(cleanUrl)
                .header("User-Agent", "ClashMeta/1.18.0 mihomo")
                .build()
            val raw = client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) {
                    error("HTTP " + resp.code)
                }
                resp.body?.string().orEmpty()
            }
            val port = applyConfigText(context, raw, displayName)
            profileCacheFile(context, profileId).writeText(raw, Charsets.UTF_8)
            WatchPrefs.mihomoSubUrl = cleanUrl
            WatchPrefs.mihomoActiveProfileId = profileId
            WatchPrefs.mihomoConfigSource = displayName
            port
        }
    }

}
