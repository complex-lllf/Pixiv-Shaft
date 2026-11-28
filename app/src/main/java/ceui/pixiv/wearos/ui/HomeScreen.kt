package ceui.pixiv.wearos.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.ThumbUp
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import androidx.wear.compose.foundation.lazy.ScalingLazyColumn
import androidx.wear.compose.foundation.lazy.rememberScalingLazyListState
import androidx.wear.compose.material3.AppScaffold
import androidx.wear.compose.material3.CompactButton
import androidx.wear.compose.material3.FilledTonalIconButton
import androidx.wear.compose.material3.Icon
import androidx.wear.compose.material3.IconButtonDefaults
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.ScreenScaffold
import androidx.wear.compose.material3.Text
import ceui.lisa.utils.Params
import ceui.pixiv.api.Client
import ceui.pixiv.api.model.Illust
import ceui.pixiv.session.SessionManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/** 首页的四个作品来源。 */
enum class FeedSource(val label: String, val icon: ImageVector) {
    RECOMMEND("推荐", Icons.Filled.Star),
    RANK("排行", Icons.Filled.ThumbUp),
    FOLLOW("关注", Icons.Filled.Person),
    BOOKMARK("收藏", Icons.Filled.Favorite),
}

/** 首页状态提到 `WatchApp` 里持有，来回切页面时列表不会被重新拉一遍。 */
class HomeState {
    var source by mutableStateOf(FeedSource.RECOMMEND)
    val feed = IllustFeedState()
}

/**
 * 首页 · 顶部常驻 6 键紧凑操作栏（推荐/排行/关注/收藏 + 搜索 + 我的）+ 弧形缩放列表。
 */
@Composable
fun HomeScreen(
    state: HomeState,
    onOpenSearch: () -> Unit,
    onOpenProfile: () -> Unit,
    onOpenDetail: (Illust) -> Unit,
) {
    val listState = rememberScalingLazyListState()
    val scope = rememberCoroutineScope()
    val feed = state.feed

    val refresh: () -> Unit = { scope.launch { loadFeed(feed, state.source, reset = true) } }
    val loadMore: () -> Unit = { scope.launch { loadFeed(feed, state.source, reset = false) } }

    LaunchedEffect(state.source) {
        feed.reset()
        loadFeed(feed, state.source, reset = true)
    }

    PagingEffect(listState = listState, state = feed, onLoadMore = loadMore)

    AppScaffold {
        ScreenScaffold(scrollState = listState) { padding ->
            ScalingLazyColumn(
                state = listState,
                contentPadding = watchContentPadding(padding),
            ) {
                illustFeed(
                    state = feed,
                    onOpenDetail = onOpenDetail,
                    header = {
                        SourceHeader(
                            current = state.source,
                            onPick = { picked -> state.source = picked },
                            onSearch = onOpenSearch,
                            onProfile = onOpenProfile,
                        )
                    },
                    footer = {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(bottom = 16.dp),
                            horizontalArrangement = Arrangement.Center,
                        ) {
                            if (!feed.finished) {
                                CompactButton(onClick = loadMore, label = { Text("加载更多") })
                            }
                            CompactButton(
                                onClick = refresh,
                                icon = { Icon(Icons.Filled.Refresh, contentDescription = null) },
                                label = { Text("刷新") },
                            )
                        }
                    },
                )
            }
        }
    }
}

@Composable
private fun SourceHeader(
    current: FeedSource,
    onPick: (FeedSource) -> Unit,
    onSearch: () -> Unit,
    onProfile: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 2.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text = current.label,
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Row(
            modifier = Modifier.padding(top = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            FeedSource.entries.forEach { source ->
                val selected = source == current
                FilledTonalIconButton(
                    onClick = { onPick(source) },
                    modifier = Modifier.size(30.dp),
                    colors = if (selected) {
                        IconButtonDefaults.filledIconButtonColors()
                    } else {
                        IconButtonDefaults.filledTonalIconButtonColors()
                    },
                ) {
                    Icon(
                        imageVector = source.icon,
                        contentDescription = source.label,
                        modifier = Modifier.size(16.dp),
                    )
                }
            }
            FilledTonalIconButton(
                onClick = onSearch,
                modifier = Modifier.size(30.dp),
                colors = IconButtonDefaults.filledTonalIconButtonColors(
                    containerColor = MaterialTheme.colorScheme.secondaryContainer,
                ),
            ) {
                Icon(
                    imageVector = Icons.Filled.Search,
                    contentDescription = "搜索",
                    modifier = Modifier.size(16.dp),
                )
            }
            FilledTonalIconButton(
                onClick = onProfile,
                modifier = Modifier.size(30.dp),
            ) {
                Icon(
                    imageVector = Icons.Filled.AccountCircle,
                    contentDescription = "我的",
                    modifier = Modifier.size(16.dp),
                )
            }
        }
    }
}

/** 拉一页数据：`reset` 为真从头拉，否则用游标翻页。 */
internal suspend fun loadFeed(
    feed: IllustFeedState,
    source: FeedSource,
    reset: Boolean,
) {
    if (reset) {
        feed.loading = true
        feed.error = null
    } else {
        if (feed.loadingMore || feed.finished || !feed.loadedOnce) {
            return
        }
        feed.loadingMore = true
    }
    try {
        val page = if (reset) fetchFirstPage(source) else fetchNextPage(feed.nextUrl)
        feed.append(page.first, page.second)
    } catch (t: Throwable) {
        if (t is CancellationException) throw t
        feed.error = "加载失败：" + (t.message ?: t.javaClass.simpleName)
    } finally {
        feed.loading = false
        feed.loadingMore = false
    }
}

private suspend fun fetchFirstPage(source: FeedSource): Pair<List<Illust>, String?> = when (source) {
    FeedSource.RECOMMEND -> {
        val home = Client.appApi.getRecommendedWorksWithRanking("illust")
        (home.ranking_illusts + home.illusts) to home.next_url
    }

    FeedSource.RANK -> {
        val page = Client.appApi.getRankingIllusts("day")
        page.illusts to page.next_url
    }

    FeedSource.FOLLOW -> {
        val page = Client.appApi.getFollowingIllusts(Params.TYPE_ALL)
        page.illusts to page.next_url
    }

    FeedSource.BOOKMARK -> {
        val page = Client.appApi.getUserBookmarkedIllusts(
            SessionManager.loggedInUid,
            Params.TYPE_PUBLIC,
        )
        page.illusts to page.next_url
    }
}

internal suspend fun fetchNextPage(nextUrl: String?): Pair<List<Illust>, String?> {
    if (nextUrl.isNullOrBlank()) {
        return emptyList<Illust>() to null
    }
    val page = Client.appApi.getNextIllust(nextUrl)
    return page.illusts.orEmpty() to page.next_url
}
