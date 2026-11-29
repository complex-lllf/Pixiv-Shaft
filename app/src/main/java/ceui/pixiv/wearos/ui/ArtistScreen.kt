package ceui.pixiv.wearos.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.wear.compose.foundation.lazy.ScalingLazyColumn
import androidx.wear.compose.foundation.lazy.rememberScalingLazyListState
import androidx.wear.compose.material3.AppScaffold
import androidx.wear.compose.material3.ButtonDefaults
import androidx.wear.compose.material3.CompactButton
import androidx.wear.compose.material3.EdgeButton
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.ScreenScaffold
import androidx.wear.compose.material3.Text
import ceui.lisa.utils.GlideUtil
import ceui.lisa.utils.Params
import ceui.loxia.User
import ceui.pixiv.actions.PixivActions
import ceui.pixiv.api.Client
import ceui.pixiv.api.model.Illust
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/** 画师主页：头像 / 昵称 / 简介 / 关注按钮 + 作品流（`next_url` 翻页）。 */
@Composable
fun ArtistScreen(
    userId: Long,
    session: IllustListSession,
    onOpenDetail: (Illust) -> Unit,
    onBack: () -> Unit,
) {
    val listState = rememberRestoredScroll(session.scroll)
    val scope = rememberCoroutineScope()
    val feed = session.feed

    var user by remember(userId) { mutableStateOf<User?>(null) }
    var followed by remember(userId) { mutableStateOf(false) }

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

    // 作品流只在第一次进来时拉；从详情返回时列表和滚动位置都还在，重新 reset 会把位置顶回顶部。
    LaunchedEffect(userId) {
        if (feed.items.isEmpty()) {
            feed.loading = true
            try {
                val works = Client.appApi.getUserSubmitIllust(userId, "illust")
                feed.append(works.illusts.orEmpty(), works.next_url)
            } catch (t: Throwable) {
                if (t is CancellationException) throw t
                feed.error = "加载失败：" + (t.message ?: t.javaClass.simpleName)
            }
            feed.loading = false
        }
        runCatching { Client.appApi.getUserProfile(userId) }.onSuccess { response ->
            user = response.user
            followed = response.user?.is_followed == true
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
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 20.dp, vertical = 2.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            val current = user
                            if (current != null) {
                                WatchImage(
                                    model = GlideUtil.getHead(current),
                                    modifier = Modifier
                                        .size(48.dp)
                                        .clip(CircleShape),
                                )
                            }
                            Text(
                                text = current?.name.orEmpty(),
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(top = 2.dp),
                            )
                            val comment = current?.comment
                            if (!comment.isNullOrBlank()) {
                                Text(
                                    text = comment,
                                    style = MaterialTheme.typography.bodyExtraSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 3,
                                    overflow = TextOverflow.Ellipsis,
                                    textAlign = TextAlign.Center,
                                    modifier = Modifier.padding(top = 2.dp),
                                )
                            }
                            Row(
                                modifier = Modifier.padding(top = 4.dp),
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                CompactButton(
                                    onClick = {
                                        if (userId > 0L) {
                                            val next = !followed
                                            followed = next
                                            runCatching {
                                                PixivActions.setUserFollow(
                                                    userId,
                                                    next,
                                                    Params.TYPE_PUBLIC,
                                                )
                                            }.onFailure { followed = !next }
                                        }
                                    },
                                    colors = if (followed) {
                                        ButtonDefaults.filledTonalButtonColors()
                                    } else {
                                        ButtonDefaults.buttonColors()
                                    },
                                    label = { Text(if (followed) "已关注" else "关注") },
                                )
                                CompactButton(
                                    onClick = loadMore,
                                    label = { Text("加载更多") },
                                )
                            }
                        }
                    },
                )
            }
        }
    }
}
