package ceui.pixiv.wearos.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.wear.compose.foundation.lazy.ScalingLazyColumn
import androidx.wear.compose.foundation.lazy.rememberScalingLazyListState
import androidx.wear.compose.material3.AppScaffold
import androidx.wear.compose.material3.ButtonDefaults
import androidx.wear.compose.material3.CircularProgressIndicator
import androidx.wear.compose.material3.CompactButton
import androidx.wear.compose.material3.FilledTonalIconButton
import androidx.wear.compose.material3.Icon
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.ScreenScaffold
import androidx.wear.compose.material3.ScrollIndicator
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

/** 排行榜周期切换。 */
enum class RankMode(val label: String, val apiValue: String) {
    DAY("日榜", "day"),
    WEEK("周榜", "week"),
    MONTH("月榜", "month"),
}

/** 收藏范围切换（公开 / 私人）。 */
enum class BookmarkMode(val label: String, val apiValue: String) {
    PUBLIC("公开", Params.TYPE_PUBLIC),
    PRIVATE("私人", Params.TYPE_PRIVATE),
}

/** 首页状态提到 `WatchApp` 里持有，来回切页面时列表不会被重新拉一遍。 */
class HomeState {
    var source by mutableStateOf(FeedSource.RECOMMEND)
    var rankMode by mutableStateOf(RankMode.DAY)
    var bookmarkMode by mutableStateOf(BookmarkMode.PUBLIC)
    val feed = IllustFeedState()

    /**
     * 首页列表的滚动位置。首页在进详情/看图时会被整个移出组合，列表 state 一起丢掉，
     * 返回就弹回顶部；把位置放在这里的 HomeState 上（它活在 WatchApp 里）才能原地返回。
     */
    val scroll = WatchScrollMemory()

    /** 上一次真正拉过数据的组合；回到首页时用它判断「要不要重新拉」。 */
    var loadedSource: FeedSource? = null
    var loadedRankMode: RankMode? = null
    var loadedBookmarkMode: BookmarkMode? = null

    /** 当前这一轮加载的 Job：切来源时先取消，避免上一来源的响应迟到写进新列表。 */
    var loadJob: kotlinx.coroutines.Job? = null
}

/**
 * 首页 · 悬浮两行式圆屏顶栏（第一行：搜索 + 我的；第二行：4 个数据源切换）+ 弧形缩放列表。
 *
 * <p>顶栏常驻在列表之上（不在列表里滚走），下滑看图时随时能点；列表顶部多留 96dp，
 * 保证第一张卡片不会压在顶栏下面。
 */
@Composable
fun HomeScreen(
    state: HomeState,
    onOpenSearch: () -> Unit,
    onOpenProfile: () -> Unit,
    onOpenDetail: (Illust) -> Unit,
) {
    val listState = rememberRestoredScroll(state.scroll)
    val scope = rememberCoroutineScope()
    val feed = state.feed

    // 顶栏随滚动收起 / 回到顶部或往回滚时呼出：读图时把整个圆面让给画面。
    val density = LocalDensity.current
    var showTopBar by remember { mutableStateOf(true) }
    var scrollAccum by remember { mutableFloatStateOf(0f) }
    var pullProgress by remember { mutableFloatStateOf(0f) }
    val hideThresholdPx = remember(density) { with(density) { 36.dp.toPx() } }
    val showThresholdPx = remember(density) { with(density) { 14.dp.toPx() } }

    // 是否真的在列表最顶部。
    //
    // 这里**不能**用 `centerItemIndex`：`autoCentering = null` 时它表示视口中心那一项，
    // 列表滚到最顶时它常常是 1 / 2 而不是 0，条件永远不成立 —— 上一版下拉刷新完全没反应就是
    // 这个原因。`canScrollBackward` 由内层 LazyListState 直接给出，是官方语义上的「还能往上滚吗」，
    // 到顶时必定为 false。
    val isAtTop by remember(listState) {
        derivedStateOf { !listState.canScrollBackward }
    }

    LaunchedEffect(isAtTop) {
        if (isAtTop) {
            showTopBar = true
            scrollAccum = 0f
        }
    }

    // 下拉刷新：整页替换首屏。必须走 replace 而不是 reset+append ——
    // append 会按 id 去重，推荐流来回就是那几十条，刷新完列表看起来一模一样，
    // 用户会以为「下拉没反应」。
    val refresh: () -> Unit = {
        if (!feed.loading) {
            state.loadJob?.cancel()
            state.loadJob = scope.launch {
                feed.loading = true
                feed.error = null
                try {
                    val page = fetchFirstPage(state.source, state.rankMode, state.bookmarkMode)
                    feed.replace(page.first, page.second)
                } catch (t: Throwable) {
                    if (t is kotlinx.coroutines.CancellationException) throw t
                    feed.error = "加载失败：" + (t.message ?: t.javaClass.simpleName)
                } finally {
                    feed.loading = false
                }
            }
        }
    }
    val loadMore: () -> Unit = {
        scope.launch { loadFeed(feed, state.source, state.rankMode, state.bookmarkMode, reset = false) }
    }

    // 下拉刷新有两条路：这条 nestedScroll（主，吃列表上报的未消费位移）+
    // WatchPullToRefresh 的 pointerInput 旁路（辅，防止个别版本拿不到 leftover）。
    val pullThresholdPx = remember(density) { with(density) { 72.dp.toPx() } }
    val haptic = rememberRefreshHaptic()
    val nestedScrollConnection = remember(hideThresholdPx, showThresholdPx, pullThresholdPx) {
        object : NestedScrollConnection {
            /**
             * 到顶下拉时，列表自己消费不掉的那部分位移会以 `available` 的形式上报到这里
             * （`overscrollEffect = null` 之后才看得到；之前被内层 overscroll 吃干净了）。
             * 这条路比 pointerInput 更贴近列表语义，作为主触发通道。
             */
            override fun onPostScroll(
                consumed: Offset,
                available: Offset,
                source: NestedScrollSource,
            ): Offset {
                val dy = available.y
                android.util.Log.i(
                    "WatchPull3",
                    "post consumed=${consumed.y} avail=$dy canBack=${listState.canScrollBackward} " +
                        "loading=${feed.loading}",
                )
                if (source != NestedScrollSource.UserInput || dy <= 0f || feed.loading || listState.canScrollBackward) {
                    return Offset.Zero
                }
                pullProgress = (pullProgress + dy / pullThresholdPx).coerceIn(0f, 1f)
                if (pullProgress >= 1f) {
                    pullProgress = 0f
                    android.util.Log.i("WatchPull3", "TRIGGER refresh (nested scroll leftover)")
                    haptic()
                    refresh()
                }
                return Offset(0f, dy)
            }

            override suspend fun onPreFling(available: Velocity): Velocity {
                // 手势结束（含轻扫）：把未拉满的进度清掉，避免下次轻触就触发。
                pullProgress = 0f
                return Velocity.Zero
            }

            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                val dy = available.y
                if (dy != 0f) {
                    android.util.Log.i(
                        "WatchPull3",
                        "pre dy=$dy canBack=${listState.canScrollBackward} src=$source",
                    )
                }
                if (dy < 0f) {
                    // 手指往上滑：顶栏收起
                    scrollAccum = if (scrollAccum < 0f) scrollAccum + dy else dy
                    if (scrollAccum <= -hideThresholdPx && !isAtTop) {
                        showTopBar = false
                    }
                } else if (dy > 0f) {
                    // 手指往下拉：顶栏呼出
                    scrollAccum = if (scrollAccum > 0f) scrollAccum + dy else dy
                    if (scrollAccum >= showThresholdPx) {
                        showTopBar = true
                    }
                }
                return Offset.Zero
            }
        }
    }


    // 回首页不主动刷新：只有换来源、换榜单周期、上次加载失败时才拉。
    // 想手动更新用列表底部的「刷新」，或者下拉。
    LaunchedEffect(state.source, state.rankMode, state.bookmarkMode) {
        showTopBar = true
        scrollAccum = 0f
        val needsLoad = state.loadedSource != state.source ||
            state.loadedRankMode != state.rankMode ||
            state.loadedBookmarkMode != state.bookmarkMode ||
            !feed.loadedOnce ||
            feed.error != null
        if (needsLoad) {
            state.loadedSource = state.source
            state.loadedRankMode = state.rankMode
            state.loadedBookmarkMode = state.bookmarkMode
            state.loadJob?.cancel()
            feed.reset()
            // 换来源 / 换榜单周期 → 回到顶部（只有用户主动切换时才重置）。
            state.scroll.reset()
            scope.launch { runCatching { listState.scrollToItem(0) } }
            state.loadJob = scope.launch {
                loadFeed(feed, state.source, state.rankMode, state.bookmarkMode, reset = true)
            }
        }
    }

    PagingEffect(listState = listState, state = feed, onLoadMore = loadMore)

    AppScaffold {
        ScreenScaffold(
            scrollState = listState,
            scrollIndicator = { ScrollIndicator(state = listState) },
        ) { padding ->
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .nestedScroll(nestedScrollConnection)
                    .then(
                        rememberPullToRefreshModifier(
                            listState = listState,
                            isRefreshing = feed.loading,
                            onRefresh = refresh,
                            onProgress = { pullProgress = it },
                        ),
                    ),
            ) {
                ScalingLazyColumn(
                    state = listState,
                    autoCentering = null,
                    // 关键：把 Wear 自带的 overscroll 效果关掉。
                    // ScalesLazyColumn 内部会挂一个 overscrollEffect
                    // 它本身就是一个 nestedScroll 节点，并且是**内层**的 —— 到顶继续下拉时它先把这段位移
                    // 吃掉（拉伸/回弹动画），外层 Box 的 onPreScroll 拿到的 available.y 就是 0，
                    // 于是「在顶部 + 往下拉」这个分支永远进不去：下拉刷新怎么改都没反应。
                    // 关掉后原始位移才会一路传到外层，手势才能真正被识别。
                    overscrollEffect = null,
                    contentPadding = watchContentPadding(padding, extraTop = 96.dp),
                ) {
                    if (state.source == FeedSource.RANK) {
                        item {
                            RankModeRow(
                                current = state.rankMode,
                                onPick = { mode -> state.rankMode = mode },
                        )
                    }
                }
                if (state.source == FeedSource.BOOKMARK) {
                    item {
                        BookmarkModeRow(
                            current = state.bookmarkMode,
                            onPick = { mode -> state.bookmarkMode = mode },
                            )
                        }
                    }
                    illustFeed(
                        state = feed,
                        onOpenDetail = onOpenDetail,
                        footer = {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(bottom = 18.dp),
                                horizontalArrangement = Arrangement.spacedBy(
                                    6.dp,
                                    Alignment.CenterHorizontally,
                                ),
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

                AnimatedVisibility(
                    visible = showTopBar,
                    modifier = Modifier.align(Alignment.TopCenter),
                    enter = slideInVertically(initialOffsetY = { -it }) + fadeIn(),
                    exit = slideOutVertically(targetOffsetY = { -it }) + fadeOut(),
                ) {
                    PersistentTopBar(
                        current = state.source,
                        onPick = { picked -> state.source = picked },
                        onSearch = onOpenSearch,
                        onProfile = onOpenProfile,
                    )
                }

                // 刷新指示器：**置顶**（放在顶栏之后声明 = 画在顶栏上面），位置贴屏幕最顶部居中。
                // 之前两个坑：① 画在顶栏之前 → 被顶栏的渐变底挡住；② 贴 top = 6.dp 又太小 → 看不见。
                // 现在固定 40dp 的高对比圆底 + 22dp 转圈，任何状态下都能一眼看到。
                if (pullProgress > 0.02f || feed.loading) {
                    val shown = if (feed.loading) 1f else pullProgress
                    Box(
                        modifier = Modifier
                            .align(Alignment.TopCenter)
                            .padding(top = 12.dp)
                            .size(40.dp)
                            .graphicsLayer {
                                alpha = 0.4f + 0.6f * shown
                                val scale = 0.8f + 0.2f * shown
                                scaleX = scale
                                scaleY = scale
                            }
                            .background(
                                color = MaterialTheme.colorScheme.primaryContainer,
                                shape = CircleShape,
                            ),
                        contentAlignment = Alignment.Center,
                    ) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(24.dp),
                            strokeWidth = 2.5.dp,
                        )
                    }
                }
            }
        }
    }
}

/**
 * 圆屏顶栏：越靠上可用弦长越窄，所以第一行只放 2 颗带字胶囊（搜索 / 我的），
 * 第二行放在圆腹处放 4 个数据源键；选中项展开成带字胶囊当标题，其余是圆形图标键。
 */
@Composable
private fun PersistentTopBar(
    current: FeedSource,
    onPick: (FeedSource) -> Unit,
    onSearch: () -> Unit,
    onProfile: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(
                Brush.verticalGradient(
                    0f to Color.Black.copy(alpha = 0.95f),
                    0.82f to Color.Black.copy(alpha = 0.86f),
                    1f to Color.Transparent,
                ),
            )
            // 34dp 起步：TimeText（时钟）画在系统安全区顶端，再高就会压在一起。
            .padding(top = 34.dp, bottom = 8.dp, start = 16.dp, end = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            CompactButton(
                onClick = onSearch,
                colors = ButtonDefaults.filledTonalButtonColors(
                    containerColor = MaterialTheme.colorScheme.secondaryContainer,
                ),
                icon = {
                    Icon(
                        imageVector = Icons.Filled.Search,
                        contentDescription = null,
                        modifier = Modifier.size(15.dp),
                    )
                },
                label = { Text("搜索") },
            )
            CompactButton(
                onClick = onProfile,
                icon = {
                    Icon(
                        imageVector = Icons.Filled.AccountCircle,
                        contentDescription = null,
                        modifier = Modifier.size(15.dp),
                    )
                },
                label = { Text("我的") },
            )
        }

        Row(
            modifier = Modifier.padding(top = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(5.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            FeedSource.entries.forEach { source ->
                val selected = source == current
                if (selected) {
                    CompactButton(
                        onClick = { onPick(source) },
                        colors = selectedButtonColors(true),
                        icon = {
                            Icon(
                                imageVector = source.icon,
                                contentDescription = null,
                                modifier = Modifier.size(15.dp),
                            )
                        },
                        label = { Text(source.label) },
                    )
                } else {
                    FilledTonalIconButton(
                        onClick = { onPick(source) },
                        modifier = Modifier.size(32.dp),
                    ) {
                        Icon(
                            imageVector = source.icon,
                            contentDescription = source.label,
                            modifier = Modifier.size(16.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun RankModeRow(
    current: RankMode,
    onPick: (RankMode) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 2.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterHorizontally),
    ) {
        RankMode.entries.forEach { mode ->
            CompactButton(
                onClick = { onPick(mode) },
                colors = selectedButtonColors(mode == current),
                label = { Text(mode.label) },
            )
        }
    }
}

@Composable
private fun BookmarkModeRow(
    current: BookmarkMode,
    onPick: (BookmarkMode) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 2.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterHorizontally),
    ) {
        BookmarkMode.entries.forEach { mode ->
            CompactButton(
                onClick = { onPick(mode) },
                colors = selectedButtonColors(mode == current),
                label = { Text(mode.label) },
            )
        }
    }
}

/** 拉一页数据：`reset` 为真从头拉，否则用游标翻页。 */
internal suspend fun loadFeed(
    feed: IllustFeedState,
    source: FeedSource,
    rankMode: RankMode = RankMode.DAY,
    bookmarkMode: BookmarkMode = BookmarkMode.PUBLIC,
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
        val page = if (reset) fetchFirstPage(source, rankMode, bookmarkMode) else fetchNextPage(feed.nextUrl)
        if (reset) {
            // 换来源 / 刷新：整页替换。用 append 的话，上一来源迟到的响应会混进来
            // （实测「收藏页的作品出现在排行页」）。
            feed.replace(page.first, page.second)
        } else {
            feed.append(page.first, page.second)
        }
    } catch (t: Throwable) {
        if (t is CancellationException) throw t
        feed.error = "加载失败：" + (t.message ?: t.javaClass.simpleName)
    } finally {
        feed.loading = false
        feed.loadingMore = false
    }
}

private suspend fun fetchFirstPage(
    source: FeedSource,
    rankMode: RankMode,
    bookmarkMode: BookmarkMode,
): Pair<List<Illust>, String?> = when (source) {
    FeedSource.RECOMMEND -> {
        val home = Client.appApi.getRecommendedWorksWithRanking("illust")
        home.illusts.orEmpty() to home.next_url
    }

    FeedSource.RANK -> {
        val page = Client.appApi.getRankingIllusts(rankMode.apiValue)
        page.illusts to page.next_url
    }

    FeedSource.FOLLOW -> {
        val page = Client.appApi.getFollowingIllusts(Params.TYPE_ALL)
        page.illusts to page.next_url
    }

    FeedSource.BOOKMARK -> {
        val page = Client.appApi.getUserBookmarkedIllusts(
            SessionManager.loggedInUid,
            bookmarkMode.apiValue,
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
