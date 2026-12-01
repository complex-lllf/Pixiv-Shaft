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
