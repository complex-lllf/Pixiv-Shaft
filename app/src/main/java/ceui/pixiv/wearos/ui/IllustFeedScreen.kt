package ceui.pixiv.wearos.ui

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.rememberCoroutineScope
import androidx.wear.compose.foundation.lazy.ScalingLazyColumn
import androidx.wear.compose.foundation.lazy.rememberScalingLazyListState
import androidx.wear.compose.material3.AppScaffold
import androidx.wear.compose.material3.CompactButton
import androidx.wear.compose.material3.EdgeButton
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.ScreenScaffold
import androidx.wear.compose.material3.Text
import androidx.compose.ui.Modifier
import ceui.pixiv.api.Client
import ceui.pixiv.api.model.Illust
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/** 相关推荐作品（`/v2/illust/related`）。 */
@Composable
fun RelatedScreen(
    illustId: Long,
    session: IllustListSession,
    onOpenDetail: (Illust) -> Unit,
    onBack: () -> Unit,
) {
    IllustPageScreen(
        routeKey = "related-$illustId",
        title = "相关作品",
        session = session,
        onBack = onBack,
        onOpenDetail = onOpenDetail,
        loadFirst = {
            val page = Client.appApi.relatedIllust(illustId)
            page.illusts.orEmpty() to page.next_url
        },
    )
}

/** 系列作品（`/v1/illust/series`）。 */
@Composable
fun SeriesScreen(
    seriesId: Long,
    session: IllustListSession,
    onOpenDetail: (Illust) -> Unit,
    onBack: () -> Unit,
) {
    IllustPageScreen(
        routeKey = "series-$seriesId",
        title = "系列作品",
        session = session,
        onBack = onBack,
        onOpenDetail = onOpenDetail,
        loadFirst = {
            val page = Client.appApi.getIllustSeries(seriesId)
            page.illusts.orEmpty() to page.next_url
        },
    )
}

/**
 * 一屏「只有作品流」的通用页：首屏由调用方给，后续用 `next_url` 翻页。
 */
@Composable
private fun IllustPageScreen(
    routeKey: String,
    title: String,
    session: IllustListSession,
    onBack: () -> Unit,
    onOpenDetail: (Illust) -> Unit,
    loadFirst: suspend () -> Pair<List<Illust>, String?>,
) {
    val listState = rememberRestoredScroll(session.scroll)
    val scope = rememberCoroutineScope()
    val feed = session.feed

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

    // 只在第一次进来时拉首屏；返回时用会话里已有的数据，避免 reset 后位置回到顶部。
    LaunchedEffect(routeKey) {
        if (feed.items.isEmpty()) {
            feed.loading = true
            try {
                val page = loadFirst()
                feed.append(page.first, page.second)
            } catch (t: Throwable) {
                if (t is CancellationException) throw t
                feed.error = "加载失败：" + (t.message ?: t.javaClass.simpleName)
            }
            feed.loading = false
        }
    }

    PagingEffect(listState = listState, state = feed, onLoadMore = loadMore)

    AppScaffold {
        ScreenScaffold(
            scrollState = listState,
            edgeButton = {
                EdgeButton(onClick = onBack) {
                    Text("返回")
                }
            },
        ) { padding ->
            ScalingLazyColumn(state = listState, autoCentering = null, contentPadding = watchContentPadding(padding)) {
                item { BackRow(onBack) }
                illustFeed(
                    state = feed,
                    onOpenDetail = onOpenDetail,
                    header = {
                        Text(
                            text = title,
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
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
