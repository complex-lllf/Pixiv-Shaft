package ceui.pixiv.wearos.ui

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.ThumbUp
import androidx.wear.compose.foundation.lazy.TransformingLazyColumn
import androidx.wear.compose.foundation.lazy.items
import androidx.wear.compose.foundation.lazy.rememberTransformingLazyColumnState
import androidx.wear.compose.material3.AppScaffold
import androidx.wear.compose.material3.ButtonGroup
import androidx.wear.compose.material3.CompactButton
import androidx.wear.compose.material3.Icon
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.ScreenScaffold
import androidx.wear.compose.material3.Text
import ceui.lisa.utils.Params
import ceui.pixiv.api.Client
import ceui.pixiv.api.model.Illust
import ceui.pixiv.session.SessionManager
import kotlinx.coroutines.CancellationException

/** 首页的四个作品来源。 */
enum class FeedSource(val label: String, val icon: ImageVector) {
    RECOMMEND("推荐", Icons.Filled.Star),
    RANK("排行", Icons.Filled.ThumbUp),
    FOLLOW("关注", Icons.Filled.Person),
    BOOKMARK("收藏", Icons.Filled.Favorite),
}

/**
 * 首页的状态提到 `WatchApp` 里持有，切到「来源」页再回来时列表不会被重新拉一遍。
 */
class HomeState {
    var source by mutableStateOf(FeedSource.RECOMMEND)
    var items by mutableStateOf<List<Illust>>(emptyList())
    var loading by mutableStateOf(false)
    var error by mutableStateOf<String?>(null)
}

/**
 * 首页 · 官方 Wear M3 `AppScaffold` + `ScreenScaffold` + `TransformingLazyColumn`。
 *
 * <p>圆表适配全部交给 `TransformingLazyColumn`：条目滚到上下边缘时自动按弧线缩放淡出，
 * 旋转表冠/表圈由 `rotaryScrollableBehavior` 原生接管，没有任何自绘弧线。
 */
@Composable
fun HomeScreen(
    state: HomeState,
    onOpenSource: () -> Unit,
    onOpenSearch: () -> Unit,
    onOpenDetail: (Illust) -> Unit,
) {
    val listState = rememberTransformingLazyColumnState()

    LaunchedEffect(state.source) {
        state.loading = true
        state.error = null
        try {
            val list = fetchFeed(state.source)
            state.items = list
            if (list.isEmpty()) {
                state.error = "这里什么都没有"
            }
        } catch (t: Throwable) {
            if (t is CancellationException) throw t
            state.error = "加载失败：" + (t.message ?: t.javaClass.simpleName)
        }
        state.loading = false
    }

    AppScaffold {
        ScreenScaffold(scrollState = listState, edgeButton = {}) { contentPadding ->
            TransformingLazyColumn(
                state = listState,
                contentPadding = contentPadding,
            ) {
                item {
                    ButtonGroup(modifier = Modifier.fillMaxWidth()) {
                        CompactButton(
                            onClick = onOpenSource,
                            icon = { Icon(state.source.icon, contentDescription = null) },
                        ) {
                            Text(text = state.source.label, maxLines = 1)
                        }
                        CompactButton(
                            onClick = onOpenSearch,
                            icon = { Icon(Icons.Filled.Search, contentDescription = "搜索") },
                        )
                    }
                }

                if (state.loading) {
                    item { StatusText("加载中…") }
                }
                state.error?.let { message ->
                    item {
                        Text(
                            text = message,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }

                items(state.items, key = { it.id }) { illust ->
                    IllustCard(illust = illust, onClick = { onOpenDetail(illust) })
                }
            }
        }
    }
}

/** 拉取一个来源的作品；网络链路（token 刷新 / 代理 / SNI）全部沿用既有 `Client.appApi`。 */
private suspend fun fetchFeed(source: FeedSource): List<Illust> = when (source) {
    FeedSource.RECOMMEND -> {
        val home = Client.appApi.getRecommendedWorksWithRanking("illust")
        (home.ranking_illusts + home.illusts).distinctBy { it.id }
    }

    FeedSource.RANK -> Client.appApi.getRankingIllusts("day").illusts.distinctBy { it.id }

    FeedSource.FOLLOW -> Client.appApi.getFollowingIllusts(Params.TYPE_ALL).illusts.distinctBy { it.id }

    FeedSource.BOOKMARK -> Client.appApi.getUserBookmarkedIllusts(
        SessionManager.loggedInUid,
        Params.TYPE_PUBLIC,
    ).illusts.distinctBy { it.id }
}
