package ceui.pixiv.wearos.ui

import android.icu.text.BreakIterator
import java.util.Locale

/**
 * 把输入框里的一整句话切成标签。
 *
 * <p>中文 / 日文没有空格，整句直接丢给 pixiv 会被当成**一个**标签，基本搜不到东西。这里用系统
 * 自带的 ICU 分词（[BreakIterator]，API 24 起就在系统里，不用额外依赖、不联网）先把整句切成词，
 * 再用空格拼回去 —— pixiv 里空格分隔的多个关键词就是「多标签搜索」。
 *
 * <p>本来就有空格 / 顿号 / 逗号的地方直接当分隔符，不再二次切分（用户写进去的标签不动）。
 */
object TagSplitter {

    /** 明确的标签分隔符：空白、中英文逗号、顿号、分号、斜杠、竖线。 */
    private val SEPARATORS = Regex("[\\s,，、;；/|]+")

    /** 单个标签最长多少 —— pixiv 标签上限 32 字，再长的切出来也没意义。 */
    private const val MAX_TAG_LENGTH = 32

    /** 切好之后的标签（已去重、已去掉纯标点片段）。 */
    fun split(text: String): List<String> {
        val cleaned = text.trim()
        if (cleaned.isEmpty()) return emptyList()
        val tags = mutableListOf<String>()
        cleaned.split(SEPARATORS)
            .filter { it.isNotBlank() }
            .forEach { chunk -> tags += splitChunk(chunk) }
        return tags.distinct()
    }

    /** 切好之后直接拼成 pixiv 的多关键词查询串。 */
    fun toQuery(text: String): String = split(text).joinToString(" ")

    private fun splitChunk(chunk: String): List<String> {
        // 按内容挑词典：有假名走日文分词，只有汉字走中文分词，其余（英文 / 数字）按空白词处理。
        val locale = when {
            chunk.any { it in '\u3040'..'\u30FF' } -> Locale.JAPANESE
            chunk.any { it in '\u4E00'..'\u9FFF' } -> Locale.CHINESE
            else -> Locale.ROOT
        }
        val pieces = runCatching {
            val iterator = BreakIterator.getWordInstance(locale)
            iterator.setText(chunk)
            val out = mutableListOf<String>()
            var start = iterator.first()
            var end = iterator.next()
            while (end != BreakIterator.DONE) {
                out += chunk.substring(start, end)
                start = end
                end = iterator.next()
            }
            out
        }.getOrNull() ?: listOf(chunk)

        // ICU 会把标点、空格也当成一个「词」吐出来，这里只留真正带文字或数字的片段。
        val words = pieces
            .map { it.trim() }
            .filter { piece -> piece.isNotEmpty() && piece.any { it.isLetterOrDigit() } }
            .map { piece -> piece.take(MAX_TAG_LENGTH) }
        // 极端输入（纯符号）切出来会是空的，那就原样还给用户，别把输入框清空。
        return words.ifEmpty { listOf(chunk) }
    }
}
