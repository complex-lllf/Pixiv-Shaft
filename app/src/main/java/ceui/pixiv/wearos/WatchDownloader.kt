package ceui.pixiv.wearos

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import ceui.lisa.utils.GlideUtil
import ceui.pixiv.api.model.Illust
import ceui.pixiv.wearos.ui.WatchToastBus
import com.bumptech.glide.Glide
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * 手表端轻量下载器。
 *
 * <p>不走被 `WearOsConfig` 裁掉的重型下载队列（多任务数据库 + 通知 + 前台服务），而是直接
 * 用**带 pixiv Referer 的 Glide 请求**把图取到本地，再写进系统相册
 * （`Pictures/PixivShaft`，Android 10+ 免权限）。
 *
 * <p>用 `asFile()` 而不是 `asBitmap().compress()`：Glide 磁盘缓存里就是服务端原始字节，
 * 直接拷贝既不会二次编码掉画质，也不用在手表上多解一张 1200px 的位图。
 */
object WatchDownloader {

    private const val ALBUM = "PixivShaft"

    /**
     * 保存单页或全部页面。
     *
     * @param pageIndex `>= 0` 只存该页；`-1` 存全部页面（多图作品）。
     */
    suspend fun saveIllust(
        context: Context,
        illust: Illust,
        pageIndex: Int = -1,
        onProgress: ((current: Int, total: Int) -> Unit)? = null,
    ): Boolean = withContext(Dispatchers.IO) {
        val totalPages = if (illust.page_count > 0) illust.page_count else 1
        val indices = if (pageIndex in 0 until totalPages) {
            listOf(pageIndex)
        } else {
            (0 until totalPages).toList()
        }

        if (indices.size == 1) {
            WatchToastBus.show("正在保存…")
        } else {
            WatchToastBus.show("开始保存 ${indices.size} 张…")
        }

        val appContext = context.applicationContext
        var success = 0
        for ((step, index) in indices.withIndex()) {
            onProgress?.invoke(step + 1, indices.size)
            if (saveOne(appContext, illust, index, totalPages)) {
                success++
            }
        }

        when {
            success == indices.size && indices.size == 1 -> WatchToastBus.show("已保存到相册")
            success == indices.size -> WatchToastBus.show("${indices.size} 张全部保存")
            success > 0 -> WatchToastBus.show("已保存 $success / ${indices.size} 张")
            else -> WatchToastBus.show("保存失败，检查网络或存储")
        }
        success > 0
    }

    private fun saveOne(
        context: Context,
        illust: Illust,
        index: Int,
        totalPages: Int,
    ): Boolean = runCatching {
        val cached = Glide.with(context)
            .asFile()
            .load(GlideUtil.getLargeImage(illust, index))
            .submit()
            .get()

        val extension = cached.extension.lowercase().let { ext ->
            when (ext) {
                "png", "jpg", "jpeg", "webp", "gif" -> ext
                else -> "jpg"
            }
        }
        val mime = when (extension) {
            "png" -> "image/png"
            "webp" -> "image/webp"
            "gif" -> "image/gif"
            else -> "image/jpeg"
        }
        val fileName = if (totalPages > 1) {
            "pixiv_${illust.id}_p${index}.$extension"
        } else {
            "pixiv_${illust.id}.$extension"
        }
        saveToGallery(context, cached, fileName, mime)
    }.getOrDefault(false)

    private fun saveToGallery(
        context: Context,
        source: File,
        fileName: String,
        mime: String,
    ): Boolean {
        val resolver = context.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, fileName)
            put(MediaStore.MediaColumns.MIME_TYPE, mime)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                put(
                    MediaStore.MediaColumns.RELATIVE_PATH,
                    Environment.DIRECTORY_PICTURES + File.separator + ALBUM,
                )
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }
        }

        val uri: Uri = runCatching {
            resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
        }.getOrNull() ?: return false

        val written = runCatching {
            resolver.openOutputStream(uri)?.use { output ->
                source.inputStream().use { input -> input.copyTo(output) }
                true
            } ?: false
        }.getOrDefault(false)

        if (!written) {
            runCatching { resolver.delete(uri, null, null) }
            return false
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            runCatching {
                val published = ContentValues().apply {
                    put(MediaStore.MediaColumns.IS_PENDING, 0)
                }
                resolver.update(uri, published, null, null)
            }
        }
        return true
    }
}
