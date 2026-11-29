package ceui.pixiv.wearos.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.wear.compose.foundation.lazy.ScalingLazyColumn
import androidx.wear.compose.foundation.lazy.rememberScalingLazyListState
import androidx.wear.compose.material3.AppScaffold
import androidx.wear.compose.material3.ButtonDefaults
import androidx.wear.compose.material3.CompactButton
import androidx.wear.compose.material3.Icon
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.ScreenScaffold
import androidx.wear.compose.material3.Text
import ceui.pixiv.api.Client
import ceui.pixiv.api.model.Illust
import ceui.pixiv.api.model.RelatedTag
import ceui.pixiv.wearos.WatchPrefs
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** 一条「相关标签」候选：真实搜索用的词 + pixiv 给的中文译名（可能没有）。 */
private data class TagSuggestion(val tag: String, val translated: String?)

/** 自动补全防抖：边打字边发请求会把 pixiv 打爆，也会让结果来回跳。 */
private const val SUGGEST_DEBOUNCE_MS = 320L

/** 「相关标签」最多显示几个 —— 手表屏就那么大，多了反而点不准。 */
private const val MAX_SUGGESTIONS = 6

/** 搜索范围（对应 `search_target`；null = 不带该参数 = 服务端默认的部分匹配）。 */
enum class SearchTargetOption(val label: String, val apiValue: String?) {
    PARTIAL("标签", null),
    EXACT("精确", "exact_match_for_tags"),
    TITLE("标题简介", "title_and_caption"),
}

/** 排序方式（对应 `sort`）。 */
enum class SortOption(val label: String, val apiValue: String) {
    NEWEST("最新", "date_desc"),
    OLDEST("最早", "date_asc"),
    POPULAR("热度", "popular_desc"),
}

/**
 * 搜索页：输入框 + 相关标签 + 搜索范围 / 排序 + 历史词条 + 结果流。
 *
 * <p>以图搜图已按要求整块移除，页面里不再有第二个「用图片搜」的入口。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SearchScreen(
    initialWord: String,
    session: SearchSession,
    onOpenDetail: (Illust) -> Unit,
    onOpenTagPicker: () -> Unit,
    onBack: () -> Unit,
) {
    val listState = rememberRestoredScroll(session.scroll)
    val scope = rememberCoroutineScope()
    val feed = session.feed

    // 输入词 / 范围 / 排序都存在会话里：进详情再返回，输入框和结果都还在。
    var history by remember { mutableStateOf(WatchPrefs.searchHistory()) }

    // 「相关标签」候选词：边打字边从 pixiv 的自动补全接口取。
    var suggestions by remember { mutableStateOf<List<TagSuggestion>>(emptyList()) }

    val focusManager = androidx.compose.ui.platform.LocalFocusManager.current
    val submit: () -> Unit = {
        // 提交后主动清焦点：Gboard 才会收起，不然搜完了键盘还压在上面。
        focusManager.clearFocus(force = true)
        val word = session.keyword.trim()
        if (word.isNotEmpty() && !feed.loading) {
            WatchPrefs.rememberSearch(word)
            history = WatchPrefs.searchHistory()
            // 记下「已经搜过的词」：输入框内容与它一致时不再弹相关标签。
            session.submitted = word
            feed.reset()
            // 提交新关键词 → 列表回到顶部。
            session.scroll.reset()
            scope.launch {
                runCatching { listState.scrollToItem(0) }
                searchFirstPage(feed, word, session.target, session.sort) { related ->
                    session.relatedTags = related
                }
            }
        }
    }
    val loadMore: () -> Unit = {
        if (!feed.loadingMore && feed.nextUrl != null) {
            scope.launch {
                feed.loadingMore = true
                try {
                    val page = fetchNextPage(feed.nextUrl)
                    feed.append(page.first, page.second)
                } catch (t: Throwable) {
                    if (t is CancellationException) throw t
                    feed.error = "加载失败：" + (t.message ?: t.javaClass.simpleName)
                }
                feed.loadingMore = false
            }
        }
    }

    LaunchedEffect(initialWord) {
        if (initialWord.isNotBlank() && feed.items.isEmpty()) {
            session.keyword = initialWord
            submit()
        }
    }
    // 相关标签：停止输入 320ms 才发请求；换词时协程自动取消，旧结果不会顶掉新的。
    LaunchedEffect(session.keyword, session.submitted) {
        val word = session.keyword.trim()
        if (word.isEmpty() || word == session.submitted) {
            suggestions = emptyList()
            return@LaunchedEffect
        }
        delay(SUGGEST_DEBOUNCE_MS)
        suggestions = runCatching {
            Client.appApi.searchAutocomplete(word)
                .getList()
                .orEmpty()
                .mapNotNull { bean ->
                    val tag = bean.getTag().trim()
                    if (tag.isEmpty()) {
                        null
                    } else {
                        TagSuggestion(tag, bean.getTranslated_name()?.trim()?.takeIf { it.isNotEmpty() })
                    }
                }
                // 译名不同但原名相同的会重复，去重后再截断。
                .distinctBy { it.tag }
                .take(MAX_SUGGESTIONS)
        }.getOrDefault(emptyList())
    }
    // 「选标签」页挑回来的词 → 并进输入框（已存在的标签不重复加），再清空待处理列表。
    val picked = session.pickedTags
    LaunchedEffect(picked.toList()) {
        if (picked.isNotEmpty()) {
            session.keyword = mergeTags(session.keyword, picked.toList())
            picked.clear()
        }
    }
    PagingEffect(listState = listState, state = feed, onLoadMore = loadMore)

    AppScaffold {
        ScreenScaffold(scrollState = listState) { padding ->
            ScalingLazyColumn(
                state = listState,
                autoCentering = null,
                contentPadding = watchContentPadding(padding),
            ) {
                illustFeed(
                    state = feed,
                    onOpenDetail = onOpenDetail,
                    header = {
                        androidx.compose.foundation.layout.Column(
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.Center,
                            ) {
                                CompactButton(
                                    onClick = onBack,
                                    icon = { Icon(Icons.Filled.Close, contentDescription = null) },
                                    label = { Text("返回") },
                                )
                                CompactButton(
                                    onClick = submit,
                                    colors = ButtonDefaults.buttonColors(),
                                    icon = { Icon(Icons.Filled.Search, contentDescription = null) },
                                    label = { Text("搜索") },
                                )
                            }
                            // 「选标签」单独占一行、做得宽一点：塞进上面那排会挤成三个小胶囊，
                            // 圆表边缘还容易被裁掉，点起来很难受。
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(start = 24.dp, end = 24.dp, top = 4.dp),
                                horizontalArrangement = Arrangement.Center,
                            ) {
                                CompactButton(
                                    onClick = onOpenTagPicker,
                                    modifier = Modifier.fillMaxWidth(0.8f),
                                    label = { Text("选标签（搜索 → 挑 → 完成）") },
                                )
                            }
                            WatchTextField(
                                value = session.keyword,
                                onValueChange = { session.keyword = it },
                                placeholder = "标签 / 作品名",
                                onSubmit = submit,
                                modifier = Modifier.padding(top = 2.dp),
                                // 键盘上的「搜索」只收键盘，不立刻搜 —— 否则相关标签根本没机会
                                // 露出来；真正发请求要点页面上的「搜索」。
                                imeActionSubmits = false,
                            )
                            // 边打字用自动补全当候选；已经搜过就用回包里的 related_tags。
                            // （自动补全偶尔对非日文输入返回空，退到 related_tags 就不会整行消失。）
                            val chips = suggestions.ifEmpty {
                                session.relatedTags
                                    .map { TagSuggestion(it.searchWord, it.translated_name?.trim()?.takeIf { t -> t.isNotEmpty() }) }
                                    .filter { it.tag.isNotEmpty() }
                                    .distinctBy { it.tag }
                                    .take(MAX_SUGGESTIONS)
                            }
                            if (chips.isNotEmpty()) {
                                Text(
                                    text = "相关标签",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(start = 24.dp, top = 6.dp),
                                )
                                FlowRow(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(start = 6.dp, end = 6.dp, top = 2.dp),
                                    horizontalArrangement = Arrangement.spacedBy(
                                        4.dp,
                                        Alignment.CenterHorizontally,
                                    ),
                                    verticalArrangement = Arrangement.spacedBy(2.dp),
                                    maxItemsInEachRow = 2,
                                ) {
                                    chips.forEach { suggestion ->
                                        CompactButton(
                                            onClick = {
                                                session.keyword = mergeTags(session.keyword, listOf(suggestion.tag))
                                                submit()
                                            },
                                            label = {
                                                Text(
                                                    text = suggestion.translated?.let {
                                                        suggestion.tag + " · " + it
                                                    } ?: suggestion.tag,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                )
                                            },
                                        )
                                    }
                                }
                            }
                            OptionRow(
                                title = "范围",
                                modifier = Modifier.padding(top = 4.dp),
                            ) {
                                SearchTargetOption.entries.forEach { option ->
                                    CompactButton(
                                        onClick = {
                                            session.target = option
                                            if (session.keyword.isNotBlank()) submit()
                                        },
                                        colors = selectedButtonColors(option == session.target),
                                        label = { Text(option.label) },
                                    )
                                }
                            }
                            OptionRow(title = "排序", modifier = Modifier.padding(top = 2.dp)) {
                                SortOption.entries.forEach { option ->
                                    CompactButton(
                                        onClick = {
                                            session.sort = option
                                            if (session.keyword.isNotBlank()) submit()
                                        },
                                        colors = selectedButtonColors(option == session.sort),
                                        label = { Text(option.label) },
                                    )
                                }
                            }
                            if (history.isNotEmpty() && session.keyword.isBlank()) {
                                Text(
                                    text = "最近搜索",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(start = 24.dp, top = 6.dp),
                                )
                                history.take(4).forEach { word ->
                                    CompactButton(
                                        onClick = {
                                            session.keyword = word
                                            submit()
                                        },
                                        modifier = Modifier.fillMaxWidth(),
                                        label = { Text(word, maxLines = 1) },
                                    )
                                }
                                CompactButton(
                                    onClick = {
                                        WatchPrefs.clearSearchHistory()
                                        history = emptyList()
                                    },
                                    modifier = Modifier.fillMaxWidth(),
                                    label = { Text("清空历史") },
                                )
                            }
                        }
                    },
                    footer = {
                        if (!feed.finished && feed.nextUrl != null) {
                            CompactButton(
                                onClick = loadMore,
                                modifier = Modifier.fillMaxWidth(),
                                label = { Text("加载更多") },
                            )
                        }
                    },
                )
            }
        }
    }
}

@Composable
private fun OptionRow(
    title: String,
    modifier: Modifier = Modifier,
    content: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit,
) {
    androidx.compose.foundation.layout.Column(modifier = modifier.fillMaxWidth()) {
        Text(
            text = title,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(start = 24.dp),
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 2.dp),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
            content = content,
        )
    }
}

private suspend fun searchFirstPage(
    feed: IllustFeedState,
    word: String,
    target: SearchTargetOption,
    sort: SortOption,
    onRelatedTags: (List<RelatedTag>) -> Unit = {},
) {
    feed.loading = true
    feed.error = null
    try {
        val page = Client.appApi.searchIllustManga(
            word = word,
            sort = sort.apiValue,
            search_target = target.apiValue,
            merge_plain_keyword_results = true,
            include_translated_tag_results = true,
        )
        feed.append(page.illusts, page.next_url)
        onRelatedTags(page.related_tags.filter { it.searchWord.isNotEmpty() })
        if (page.illusts.isEmpty()) {
            feed.error = "没有找到作品"
        }
    } catch (t: Throwable) {
        if (t is CancellationException) throw t
        feed.error = "搜索失败：" + (t.message ?: t.javaClass.simpleName)
    }
    feed.loading = false
}

/**
 * 把 [tags] 并进搜索词：按空格拆开已有的标签，重复的（忽略大小写）不重复加。
 *
 * <p>pixiv 里空格分隔的多个关键词 = 多标签搜索，所以「选标签」挑回来的词直接接在后面。
 */
private fun mergeTags(keyword: String, tags: List<String>): String {
    val words = keyword.split(" ")
        .map { it.trim() }
        .filter { it.isNotEmpty() }
        .toMutableList()
    tags.map { it.trim() }
        .filter { it.isNotEmpty() }
        .forEach { tag ->
            if (words.none { it.equals(tag, ignoreCase = true) }) {
                words += tag
            }
        }
    return words.joinToString(" ")
}