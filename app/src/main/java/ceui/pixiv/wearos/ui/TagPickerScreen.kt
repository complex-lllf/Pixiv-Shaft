package ceui.pixiv.wearos.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.wear.compose.foundation.lazy.ScalingLazyColumn
import androidx.wear.compose.foundation.lazy.items
import androidx.wear.compose.foundation.lazy.rememberScalingLazyListState
import androidx.wear.compose.material3.AppScaffold
import androidx.wear.compose.material3.CompactButton
import androidx.wear.compose.material3.EdgeButton
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.ScreenScaffold
import androidx.wear.compose.material3.Text
import ceui.pixiv.api.Client
import ceui.pixiv.api.model.Illust
import ceui.pixiv.api.model.RelatedTag
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/**
 * 选标签页：搜一个词 → 列出相关标签 → 点着挑（可以连点多个）→「完成」带回搜索页。
 *
 * <p>数据只用一个接口：`/v1/search/illust` 回包里的 `related_tags`（pixiv 自己算的相关标签，
 * 带中文译名）。少读一次自动补全，就不会出现「搜索能用、候选词却空白」的割裂感；
 * 万一某个词没带 related_tags，就退回到「从结果作品里数标签」——怎么都有东西可选。
 *
 * <p>挑中的词先存在本页，按「完成」才写回 [SearchSession.pickedTags]；直接返回等于放弃。
 */
@Composable
fun TagPickerScreen(
    session: SearchSession,
    onBack: () -> Unit,
) {
    val listState = rememberScalingLazyListState()
    val scope = rememberCoroutineScope()

    // 进页面时带上是搜索页正在输入/搜索的词，少敲一遍。
    var query by remember { mutableStateOf(session.submitted.ifBlank { session.keyword }) }
    var tags by remember { mutableStateOf<List<RelatedTag>>(emptyList()) }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val selected = remember { mutableStateListOf<String>() }

    suspend fun loadTags() {
        val word = query.trim()
        if (word.isEmpty() || loading) return
        loading = true
        error = null
        try {
            val page = Client.appApi.searchIllustManga(
                word = word,
                sort = SortOption.NEWEST.apiValue,
                search_target = null,
                merge_plain_keyword_results = true,
                include_translated_tag_results = true,
            )
            val related = page.related_tags.filter { it.searchWord.isNotEmpty() }
            tags = (related.ifEmpty { harvestTags(page.illusts) })
                .distinctBy { it.searchWord.lowercase() }
                .take(MAX_PICKER_TAGS)
            if (tags.isEmpty()) {
                error = "没找到相关标签，换个词试试"
            }
        } catch (t: Throwable) {
            if (t is CancellationException) throw t
            error = "加载失败：" + (t.message ?: t.javaClass.simpleName)
        }
        loading = false
    }

    AppScaffold {
        ScreenScaffold(
            scrollState = listState,
            edgeButton = { EdgeButton(onClick = onBack) { Text("返回") } },
        ) { padding ->
            ScalingLazyColumn(
                state = listState,
                autoCentering = null,
                contentPadding = watchContentPadding(padding),
            ) {
                item { BackRow(onBack) }
                item {
                    Text(
                        text = "选标签",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                item {
                    WatchTextField(
                        value = query,
                        onValueChange = { query = it },
                        placeholder = "输入关键词",
                        // 这页就是要「输入完立刻看候选」，所以键盘上的搜索键直接触发。
                        onSubmit = { scope.launch { loadTags() } },
                    )
                }
                item {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.Center,
                    ) {
                        CompactButton(
                            onClick = { scope.launch { loadTags() } },
                            label = { Text("搜相关标签") },
                        )
                    }
                }
                if (loading) {
                    item { StatusText("加载中…") }
                }
                error?.let { message ->
                    item { StatusText(message) }
                }
                items(tags, key = { it.searchWord }) { tag ->
                    val picked = selected.contains(tag.searchWord)
                    CompactButton(
                        onClick = {
                            if (picked) {
                                selected.remove(tag.searchWord)
                            } else {
                                selected += tag.searchWord
                            }
                        },
                        modifier = Modifier.fillMaxWidth(),
                        colors = selectedButtonColors(picked),
                        label = {
                            Text(
                                text = (if (picked) "✓ " else "") + pickerLabel(tag),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        },
                    )
                }
                if (tags.isNotEmpty()) {
                    item {
                        CompactButton(
                            onClick = {
                                if (selected.isNotEmpty()) {
                                    session.pickedTags += selected
                                }
                                onBack()
                            },
                            modifier = Modifier.fillMaxWidth(),
                            label = {
                                Text(
                                    if (selected.isEmpty()) {
                                        "直接返回"
                                    } else {
                                        "完成（${selected.size} 个）"
                                    },
                                )
                            },
                        )
                    }
                }
            }
        }
    }
}

/** 一条候选标签写完：原标签 + 译名（有的话）。 */
private fun pickerLabel(tag: RelatedTag): String {
    val word = tag.searchWord
    val translated = tag.translated_name?.trim().orEmpty()
    return if (translated.isEmpty() || translated.equals(word, ignoreCase = true)) {
        word
    } else {
        word + " · " + translated
    }
}

/** 兜底：回包里没有 related_tags 时，从结果作品的标签里按出现次数挑。 */
private fun harvestTags(illusts: List<Illust>): List<RelatedTag> {
    val counts = HashMap<String, Int>()
    val byName = HashMap<String, RelatedTag>()
    illusts.forEach { illust ->
        illust.tags.orEmpty().forEach { tag ->
            val name = tag.name?.trim().orEmpty()
            if (name.isEmpty()) return@forEach
            val key = name.lowercase()
            counts[key] = (counts[key] ?: 0) + 1
            if (!byName.containsKey(key)) {
                byName[key] = RelatedTag(tag = name, translated_name = tag.translated_name)
            }
        }
    }
    return byName.keys
        .sortedByDescending { counts[it] ?: 0 }
        .mapNotNull { byName[it] }
}

/** 一次最多列多少个标签：手表上再多也点不到。 */
private const val MAX_PICKER_TAGS = 24
