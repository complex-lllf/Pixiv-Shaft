package ceui.pixiv.wearos

import android.content.Context
import java.io.File

/**
 * 临时诊断日志：写到 App 的**外部私有目录**，这样 `adb shell cat` 就能读，
 * 不像 logcat 那样会被刷掉、也不像内部 filesDir 那样拿不到。
 *
 * <p>排查完就删。
 */
object WatchDiag {

    @Volatile
    private var file: File? = null

    fun init(context: Context) {
        if (file != null) {
            return
        }
        runCatching {
            val dir = File(context.getExternalFilesDir(null) ?: context.filesDir, "diag")
            dir.mkdirs()
            val target = File(dir, "diag.log")
            target.writeText("")
            file = target
        }
    }

    fun log(message: String) {
        runCatching {
            val target = file ?: return
            val line = java.text.SimpleDateFormat("HH:mm:ss.SSS", java.util.Locale.US)
                .format(java.util.Date()) + " " + message
            target.appendText(line + "\n")
            android.util.Log.i("WatchDiag", message)
        }
    }
}
