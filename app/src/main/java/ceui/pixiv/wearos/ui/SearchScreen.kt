package ceui.pixiv.wearos.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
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
import androidx.wear.compose.foundation.lazy.items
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

/** 搜索大类切换（图片包含插画与漫画 / 作者）。 */
enum class SearchMode(val label: String) {
    ILLUST("图片"),
    USER("作者"),
}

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
 * 搜索页：图片 / 作者分类切换 + 已固化标签胶囊 + Gboard 输入框 + 联想标签 + 搜索范围 / 排序 + 历史词条 + 结果流。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SearchScreen(
    initialWord: String,
    session: SearchSession,
    onOpenDetail: (Illust) -> Unit,
    onOpenArtist: (Long) -> Unit = {},
    onBack: () -> Unit,
) {
    val listState = rememberRestoredScroll(session.scroll)
    val scope = rememberCoroutineScope()
    val feed = session.feed

    var history by remember { mutableStateOf(WatchPrefs.searchHistory()) }
    var suggestions by remember { mutableStateOf<List<TagSuggestion>>(emptyList()) }
    val focusManager = androidx.compose.ui.platform.LocalFocusManager.current

    val submit: () -> Unit = {
        focusManager.clearFocus(force = true)
        val word = buildSearchQuery(session.selectedTags, session.keyword)
        if (word.isNotEmpty()) {
            if (session.searchMode == SearchMode.ILLUST && !feed.loading) {
                WatchPrefs.rememberSearch(word)
                history = WatchPrefs.searchHistory()
                session.submitted = word
                feed.reset()
                session.scroll.reset()
                scope.launch {
                    runCatching { listState.scrollToItem(0) }
                    searchFirstPage(feed, word, session.target, session.sort) { related ->
                        session.relatedTags = related
                    }
                }
            } else if (session.searchMode == SearchMode.USER && !session.userLoading) {
                WatchPrefs.rememberSearch(word)
                history = WatchPrefs.searchHistory()
                session.submitted = word
                session.users = emptyList()
                session.userNextUrl = null
                session.userError = null
                session.userFinished = false
                session.scroll.reset()
                scope.launch {
                    runCatching { listState.scrollToItem(0) }
                    session.userLoading = true
                    try {
                        val page = Client.appApi.searchUser(word)
                        val list = page.user_previews.orEmpty().mapNotNull { it.user }
                        session.users = list
                        session.userNextUrl = page.next_url
                        session.userFinished = page.next_url.isNullOrBlank()
                        if (list.isEmpty()) {
                            session.userError = "没有找到作者"
                        }
                    } catch (t: Throwable) {
                        if (t is CancellationException) throw t
                        session.userError = "搜索失败：" + (t.message ?: t.javaClass.simpleName)
                    }
                    session.userLoading = false
                }
            }
        }
    }
    val loadMore: () -> Unit = {
        if (session.searchMode == SearchMode.ILLUST) {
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
        } else {
            val next = session.userNextUrl
            if (!session.userLoadingMore && !next.isNullOrBlank()) {
                scope.launch {
                    session.userLoadingMore = true
                    try {
                        val page = Client.appApi.getNextSimpleUser(next)
                        val more = page.user_previews.orEmpty().mapNotNull { it.user }
                        session.users = (session.users + more).distinctBy { it.id }
                        session.userNextUrl = page.next_url
                        session.userFinished = page.next_url.isNullOrBlank() || more.isEmpty()
                    } catch (t: Throwable) {
                        if (t is CancellationException) throw t
                        session.userError = "加载失败：" + (t.message ?: t.javaClass.simpleName)
                    }
                    session.userLoadingMore = false
                }
            }
        }
    }

    LaunchedEffect(initialWord) {
        if (initialWord.isNotBlank() && feed.items.isEmpty() && session.selectedTags.isEmpty()) {
            session.searchMode = SearchMode.ILLUST
            session.selectedTags.add(initialWord.trim())
            session.keyword = ""
            submit()
        }
    }

    // 联想标签：停止输入 320ms 才发请求；换词时协程自动取消。
    LaunchedEffect(session.keyword, session.searchMode) {
        val word = session.keyword.trim()
        if (word.isEmpty() || session.searchMode != SearchMode.ILLUST) {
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
                .distinctBy { it.tag }
                .take(MAX_SUGGESTIONS)
        }.getOrDefault(emptyList())
    }

    if (session.searchMode == SearchMode.ILLUST) {
        PagingEffect(listState = listState, state = feed, onLoadMore = loadMore)
    }

    AppScaffold {
        ScreenScaffold(scrollState = listState) { padding ->
            ScalingLazyColumn(
                state = listState,
                autoCentering = null,
                contentPadding = watchContentPadding(padding),
            ) {
                item {
                    androidx.compose.foundation.layout.Column(
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
                            verticalAlignment = Alignment.CenterVertically,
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

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 6.dp),
                            horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            SearchMode.entries.forEach { mode ->
                                CompactButton(
                                    onClick = {
                                        if (session.searchMode != mode) {
                                            session.searchMode = mode
                                            if (mode == SearchMode.USER) {
                                                session.selectedTags.clear()
                                                suggestions = emptyList()
                                            }
                                            if (buildSearchQuery(session.selectedTags, session.keyword).isNotEmpty()) {
                                                submit()
                                            }
                                        }
                                    },
                                    colors = selectedButtonColors(mode == session.searchMode),
                                    label = { Text(mode.label) },
                                )
                            }
                        }

                        // 已固化的标签胶囊区（点击胶囊或 × 单独取消标签）
                        if (session.searchMode == SearchMode.ILLUST && session.selectedTags.isNotEmpty()) {
                            FlowRow(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(start = 10.dp, end = 10.dp, top = 6.dp),
                                horizontalArrangement = Arrangement.spacedBy(
                                    4.dp,
                                    Alignment.CenterHorizontally,
                                ),
                                verticalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                session.selectedTags.toList().forEach { tag ->
                                    CompactButton(
                                        onClick = { session.selectedTags.remove(tag) },
                                        colors = selectedButtonColors(true),
                                        label = {
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                                            ) {
                                                Text(
                                                    text = tag,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                )
                                                Icon(
                                                    imageVector = Icons.Filled.Close,
                                                    contentDescription = "移除标签 $tag",
                                                    modifier = Modifier
                                                        .size(14.dp)
                                                        .clickable { session.selectedTags.remove(tag) },
                                                )
                                            }
                                        },
                                    )
                                }
                                if (session.selectedTags.size > 2) {
                                    CompactButton(
                                        onClick = { session.selectedTags.clear() },
                                        colors = ButtonDefaults.filledTonalButtonColors(
                                            containerColor = MaterialTheme.colorScheme.errorContainer,
                                        ),
                                        label = {
                                            Text(
                                                text = "清空",
                                                color = MaterialTheme.colorScheme.onErrorContainer,
                                            )
                                        },
                                    )
                                }
                            }
                        }

                        WatchTextField(
                            value = session.keyword,
                            onValueChange = { session.keyword = it },
                            placeholder = when {
                                session.searchMode == SearchMode.USER -> "作者名"
                                session.selectedTags.isEmpty() -> "标签 / 作品名"
                                else -> "继续追加标签…"
                            },
                            onSubmit = submit,
                            modifier = Modifier.padding(top = 6.dp),
                            imeActionSubmits = false,
                        )

                        val chips = if (session.searchMode != SearchMode.ILLUST) {
                            emptyList()
                        } else {
                            suggestions.ifEmpty {
                                session.relatedTags
                                    .map {
                                        TagSuggestion(
                                            it.searchWord,
                                            it.translated_name?.trim()?.takeIf { t -> t.isNotEmpty() },
                                        )
                                    }
                                    .filter { it.tag.isNotEmpty() }
                                    .distinctBy { it.tag }
                                    .take(MAX_SUGGESTIONS)
                            }.filter { candidate ->
                                session.selectedTags.none { it.equals(candidate.tag, ignoreCase = true) }
                            }
                        }

                        if (session.searchMode == SearchMode.ILLUST && chips.isNotEmpty()) {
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
                                            if (session.selectedTags.none { it.equals(suggestion.tag, ignoreCase = true) }) {
                                                session.selectedTags.add(suggestion.tag)
                                            }
                                            session.keyword = ""
                                            suggestions = emptyList()
                                            focusManager.clearFocus(force = true)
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

                        if (session.searchMode == SearchMode.ILLUST) {
                            OptionRow(
                                title = "范 围",
                                modifier = Modifier.padding(top = 4.dp),
                            ) {
                                SearchTargetOption.entries.forEach { option ->
                                    CompactButton(
                                        onClick = {
                                            session.target = option
                                            if (session.selectedTags.isNotEmpty() || session.keyword.isNotBlank()) submit()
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
                                            if (session.selectedTags.isNotEmpty() || session.keyword.isNotBlank()) submit()
                                        },
                                        colors = selectedButtonColors(option == session.sort),
                                        label = { Text(option.label) },
                                    )
                                }
                            }

                            OptionRow(title = "收藏数过滤", modifier = Modifier.padding(top = 2.dp)) {
                                listOf("1000", "5000", "10000").forEach { num ->
                                    val userTag = "${num}users入り"
                                    val active = session.selectedTags.any { it.equals(userTag, ignoreCase = true) }
                                    CompactButton(
                                        onClick = {
                                            session.selectedTags.removeAll { it.endsWith("users入り", ignoreCase = true) }
                                            if (!active) {
                                                session.selectedTags.add(userTag)
                                            }
                                            if (session.selectedTags.isNotEmpty() || session.keyword.isNotBlank()) submit()
                                        },
                                        colors = selectedButtonColors(active),
                                        label = { Text("${num}+") },
                                    )
                                }
                            }
                        }

                        if (history.isNotEmpty() && session.keyword.isBlank() && session.selectedTags.isEmpty()) {
                            Text(
                                text = "最近搜索",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(start = 24.dp, top = 6.dp),
                            )
                            history.take(4).forEach { word ->
                                CompactButton(
                                    onClick = {
                                        if (session.searchMode == SearchMode.ILLUST) {
                                            session.selectedTags.clear()
                                            word.split(" ")
                                                .map { it.trim() }
                                                .filter { it.isNotEmpty() }
                                                .forEach { session.selectedTags.add(it) }
                                            session.keyword = ""
                                        } else {
                                            session.selectedTags.clear()
                                            session.keyword = word
                                        }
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
                }

                if (session.searchMode == SearchMode.ILLUST) {
                    illustFeed(
                        state = feed,
                        onOpenDetail = onOpenDetail,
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
                } else {
                    if (session.userLoading && session.users.isEmpty()) {
                        item { StatusText("搜索中…") }
                    }
                    session.userError?.let { msg ->
                        item { StatusText(msg) }
                    }
                    items(session.users, key = { "search_user_${it.id}" }) { user ->
                        WatchUserCard(user = user, onClick = { onOpenArtist(user.id) })
                    }
                    if (!session.userFinished && session.userNextUrl != null) {
                        item {
                            CompactButton(
                                onClick = loadMore,
                                modifier = Modifier.fillMaxWidth(),
                                label = { Text("加载更多") },
                            )
                        }
                    }
                }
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
            verticalAlignment = Alignment.CenterVertically,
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

/** 把已固化的标签胶囊与输入框残留散词去重合并，只拼接原始日文 tag 名。 */
private fun buildSearchQuery(selectedTags: List<String>, draftKeyword: String): String {
    val result = mutableListOf<String>()
    selectedTags.forEach { tag ->
        val t = tag.trim()
        if (t.isNotEmpty() && result.none { it.equals(t, ignoreCase = true) }) {
            result += t
        }
    }
    draftKeyword.split(" ").forEach { part ->
        val p = part.trim()
        if (p.isNotEmpty() && result.none { it.equals(p, ignoreCase = true) }) {
            result += p
        }
    }
    return result.joinToString(" ")
}
