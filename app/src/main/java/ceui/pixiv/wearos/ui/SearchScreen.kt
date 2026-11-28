package ceui.pixiv.wearos.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.wear.compose.foundation.lazy.ScalingLazyColumn
import androidx.wear.compose.foundation.lazy.rememberScalingLazyListState
import androidx.wear.compose.material3.AppScaffold
import androidx.wear.compose.material3.ButtonDefaults
import androidx.wear.compose.material3.CompactButton
import androidx.wear.compose.material3.EdgeButton
import androidx.wear.compose.material3.Icon
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.ScreenScaffold
import androidx.wear.compose.material3.Text
import ceui.pixiv.api.Client
import ceui.pixiv.api.model.Illust
import ceui.pixiv.wearos.WatchPrefs
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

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
 * 搜索页：输入框 + 搜索范围 / 排序 + 历史词条 + 结果流。
 *
 * <p>以图搜图已按要求整块移除，页面里不再有第二个「用图片搜」的入口。
 */
@Composable
fun SearchScreen(
    initialWord: String,
    onOpenDetail: (Illust) -> Unit,
    onBack: () -> Unit,
) {
    val listState = rememberScalingLazyListState()
    val scope = rememberCoroutineScope()
    val feed = rememberFeedState()

    var keyword by remember(initialWord) { mutableStateOf(initialWord) }
    var target by remember { mutableStateOf(SearchTargetOption.PARTIAL) }
    var sort by remember { mutableStateOf(SortOption.NEWEST) }
    var history by remember { mutableStateOf(WatchPrefs.searchHistory()) }

    val submit: () -> Unit = {
        val word = keyword.trim()
        if (word.isNotEmpty() && !feed.loading) {
            WatchPrefs.rememberSearch(word)
            history = WatchPrefs.searchHistory()
            feed.reset()
            scope.launch { searchFirstPage(feed, word, target, sort) }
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
        if (initialWord.isNotBlank()) {
            submit()
        }
    }
    PagingEffect(listState = listState, state = feed, onLoadMore = loadMore)

    AppScaffold {
        ScreenScaffold(
            scrollState = listState,
            edgeButton = {
                EdgeButton(onClick = submit) {
                    Text("搜索")
                }
            },
        ) { padding ->
            ScalingLazyColumn(
                state = listState,
                contentPadding = padding,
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
                            }
                            WatchTextField(
                                value = keyword,
                                onValueChange = { keyword = it },
                                placeholder = "标签 / 作品名",
                                onSubmit = submit,
                                modifier = Modifier.padding(top = 2.dp),
                            )
                            OptionRow(
                                title = "范围",
                                modifier = Modifier.padding(top = 4.dp),
                            ) {
                                SearchTargetOption.entries.forEach { option ->
                                    CompactButton(
                                        onClick = {
                                            target = option
                                            if (keyword.isNotBlank()) submit()
                                        },
                                        colors = if (option == target) {
                                            ButtonDefaults.filledTonalButtonColors()
                                        } else {
                                            ButtonDefaults.buttonColors()
                                        },
                                        label = { Text(option.label) },
                                    )
                                }
                            }
                            OptionRow(title = "排序", modifier = Modifier.padding(top = 2.dp)) {
                                SortOption.entries.forEach { option ->
                                    CompactButton(
                                        onClick = {
                                            sort = option
                                            if (keyword.isNotBlank()) submit()
                                        },
                                        colors = if (option == sort) {
                                            ButtonDefaults.filledTonalButtonColors()
                                        } else {
                                            ButtonDefaults.buttonColors()
                                        },
                                        label = { Text(option.label) },
                                    )
                                }
                            }
                            if (history.isNotEmpty() && keyword.isBlank()) {
                                Text(
                                    text = "最近搜索",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(start = 24.dp, top = 6.dp),
                                )
                                history.take(4).forEach { word ->
                                    CompactButton(
                                        onClick = {
                                            keyword = word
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
        if (page.illusts.isEmpty()) {
            feed.error = "没有找到作品"
        }
    } catch (t: Throwable) {
        if (t is CancellationException) throw t
        feed.error = "搜索失败：" + (t.message ?: t.javaClass.simpleName)
    }
    feed.loading = false
}
