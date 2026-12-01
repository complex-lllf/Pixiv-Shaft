package ceui.pixiv.wearos.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.Person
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.wear.compose.foundation.lazy.ScalingLazyColumn
import androidx.wear.compose.foundation.lazy.rememberScalingLazyListState
import androidx.wear.compose.material3.AppScaffold
import androidx.wear.compose.material3.Card
import androidx.wear.compose.material3.CardDefaults
import androidx.wear.compose.material3.CompactButton
import androidx.wear.compose.material3.EdgeButton
import androidx.wear.compose.material3.FilledTonalIconButton
import androidx.wear.compose.material3.Icon
import androidx.wear.compose.material3.IconButtonDefaults
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.ScreenScaffold
import androidx.wear.compose.material3.Text
import ceui.lisa.utils.GlideUtil
import ceui.lisa.utils.Params
import ceui.pixiv.actions.PixivActions
import ceui.pixiv.api.Client
import ceui.pixiv.api.model.Illust
import ceui.pixiv.wearos.WatchDownloader
import kotlinx.coroutines.launch

/**
 * 作品详情 · M3 卡片流。
 *
 * <p>1. 顶部大圆角预览卡（点卡片进全屏看图，多图带页码胶囊）；
 * 2. 收藏 / 关注 / 保存到相册三键行；
 * 3. 标题 + 画师名片卡（点进画师主页）、可横滑标签、相关/系列入口。
 *
 * <p>进页面时补一次 `/v1/illust/detail`：列表给的是精简 bean，多图作品的 `meta_pages` 常常是
 * 空的，不补这一步，点进看图页只会重复看到封面同一张图。
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun DetailScreen(
    illust: Illust,
    onBack: () -> Unit,
    onOpenViewer: (Illust) -> Unit,
    onOpenArtist: (Long) -> Unit,
    onOpenTag: (String) -> Unit,
    onOpenRelated: () -> Unit,
    onOpenSeries: (Long) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val haptic = rememberRefreshHaptic()
    val listState = rememberScalingLazyListState(initialCenterItemIndex = 0)

    var detail by remember(illust.id) { mutableStateOf(illust) }
    val bookmarked = WatchBookmarkStore.isBookmarked(detail)
    var followed by remember(illust.id) { mutableStateOf(illust.user?.is_followed == true) }
    var saving by remember(illust.id) { mutableStateOf(false) }
    val tags = remember(detail.id) { detail.tags?.mapNotNull { it?.name }?.take(6).orEmpty() }

    LaunchedEffect(illust.id) {
        ceui.pixiv.wearos.WatchPrefs.recordBrowseHistory(illust)
        runCatching { Client.appApi.getIllust(illust.id) }
            .onSuccess { response ->
                response.illust?.let { full ->
                    detail = full
                    ceui.pixiv.wearos.WatchPrefs.recordBrowseHistory(full)
                    WatchBookmarkStore.update(full.id, full.isBookmarked)
                    followed = full.user?.is_followed == true
                }
            }
    }

    val pageCount = if (detail.page_count > 0) detail.page_count else 1

    AppScaffold {
        ScreenScaffold(
            scrollState = listState,
            edgeButton = {
                EdgeButton(onClick = onBack) {
                    Text("返回")
                }
            },
        ) { padding ->
            ScalingLazyColumn(
                state = listState,
                autoCentering = null,
                contentPadding = watchContentPadding(padding, extraHorizontal = 16.dp),
            ) {
                item { BackRow(onBack) }

                // 1. 顶部预览卡
                item {
                    val shape = CardDefaults.shape
                    Card(
                        onClick = { onOpenViewer(detail) },
                        modifier = Modifier.fillMaxWidth(),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                        ),
                        contentPadding = PaddingValues(0.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(164.dp),
                        ) {
                            WatchImage(
                                model = GlideUtil.getLargeImage(detail, 0),
                                modifier = Modifier
                                    .fillMaxSize()
                                    .clip(shape),
                                contentScale = ContentScale.Crop,
                                targetSize = 1024,
                            )
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .clip(shape)
                                    .background(
                                        Brush.verticalGradient(
                                            0.55f to Color.Transparent,
                                            1f to Color.Black.copy(alpha = 0.85f),
                                        ),
                                    ),
                            )
                            Row(
                                modifier = Modifier
                                    .align(Alignment.BottomCenter)
                                    .padding(bottom = 8.dp)
                                    .height(24.dp)
                                    .background(
                                        color = MaterialTheme.colorScheme.primaryContainer
                                            .copy(alpha = 0.92f),
                                        shape = CircleShape,
                                    )
                                    .padding(horizontal = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Fullscreen,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                    modifier = Modifier.size(14.dp),
                                )
                                Text(
                                    text = if (pageCount > 1) {
                                        "全屏看图 (${pageCount}P)"
                                    } else {
                                        "全屏看图"
                                    },
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                                )
                            }
                        }
                    }
                }

                // 2. 收藏 / 关注 / 保存
                item {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(
                            8.dp,
                            Alignment.CenterHorizontally,
                        ),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(
                            modifier = Modifier
                                .size(48.dp)
                                .clip(CircleShape)
                                .background(
                                    if (bookmarked) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        MaterialTheme.colorScheme.secondaryContainer
                                    },
                                )
                                .combinedClickable(
                                    onClick = {
                                        val next = !bookmarked
                                        WatchBookmarkStore.update(detail.id, next)
                                        runCatching {
                                            PixivActions.setIllustBookmark(detail.copy(is_bookmarked = !next), next, Params.TYPE_PUBLIC)
                                        }.onSuccess {
                                            WatchToastBus.show(if (next) "已加入公开收藏" else "已取消收藏")
                                        }.onFailure {
                                            WatchBookmarkStore.update(detail.id, !next)
                                            WatchToastBus.show("操作失败，请检查网络连接")
                                        }
                                    },
                                    onLongClick = {
                                        haptic()
                                        val prev = bookmarked

                                        WatchBookmarkStore.update(detail.id, true)
                                        runCatching {
                                            PixivActions.setIllustBookmark(detail.copy(is_bookmarked = false), true, Params.TYPE_PRIVATE)
                                        }.onSuccess {
                                            WatchToastBus.show("已加入私人收藏")
                                        }.onFailure {
                                            WatchBookmarkStore.update(detail.id, prev)
                                            WatchToastBus.show("私人收藏失败，请稍后重试")
                                        }
                                    },
                                ),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Favorite,
                                contentDescription = "收藏（长按私人收藏）",
                                tint = if (bookmarked) {
                                    MaterialTheme.colorScheme.onPrimary
                                } else {
                                    MaterialTheme.colorScheme.onSecondaryContainer
                                },
                            )
                        }

                        val userId = detail.user?.id ?: 0L
                        FilledTonalIconButton(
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
                                    }.onSuccess {
                                        WatchToastBus.show(
                                            if (next) "已关注画师" else "已取消关注",
                                        )
                                    }.onFailure {
                                        followed = !next
                                        WatchToastBus.show("操作失败，请检查网络连接")
                                    }
                                }
                            },
                            colors = if (followed) {
                                IconButtonDefaults.filledIconButtonColors()
                            } else {
                                IconButtonDefaults.filledTonalIconButtonColors()
                            },
                        ) {
                            Icon(Icons.Filled.Person, contentDescription = "关注")
                        }

                        FilledTonalIconButton(
                            onClick = {
                                if (!saving) {
                                    saving = true
                                    scope.launch {
                                        WatchDownloader.saveIllust(context, detail, pageIndex = -1)
                                        saving = false
                                    }
                                }
                            },
                            colors = IconButtonDefaults.filledTonalIconButtonColors(
                                containerColor = MaterialTheme.colorScheme.secondaryContainer,
                            ),
                        ) {
                            Icon(Icons.Filled.Download, contentDescription = "保存到相册")
                        }
                    }
                }

                // 3. 标题 + 画师
                item {
                    Card(
                        onClick = {
                            val id = detail.user?.id ?: 0L
                            if (id > 0L) {
                                onOpenArtist(id)
                            }
                        },
                        modifier = Modifier.fillMaxWidth(),
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.surfaceContainer,
                        ),
                    ) {
                        Column(modifier = Modifier.fillMaxWidth()) {
                            Text(
                                text = detail.title.orEmpty(),
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Row(
                                modifier = Modifier.padding(top = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                detail.user?.let { author ->
                                    WatchImage(
                                        model = GlideUtil.getHead(author),
                                        modifier = Modifier
                                            .size(20.dp)
                                            .clip(CircleShape),
                                        targetSize = 96,
                                    )
                                }
                                Text(
                                    text = detail.user?.name.orEmpty(),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.primary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f),
                                )
                                Text(
                                    text = "♥ " + (detail.total_bookmarks ?: 0),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }

                // 4. 标签
                if (tags.isNotEmpty()) {
                    item {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            tags.forEach { tag ->
                                CompactButton(
                                    onClick = { onOpenTag(tag) },
                                    label = {
                                        Text(
                                            text = "#$tag",
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    },
                                )
                            }
                        }
                    }
                }

                // 5. 相关 / 系列
                item {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 12.dp),
                        horizontalArrangement = Arrangement.spacedBy(
                            6.dp,
                            Alignment.CenterHorizontally,
                        ),
                    ) {
                        CompactButton(onClick = onOpenRelated, label = { Text("相关作品") })
                        val seriesId = detail.series?.id ?: 0L
                        if (seriesId > 0L) {
                            CompactButton(
                                onClick = { onOpenSeries(seriesId) },
                                label = { Text("查看系列") },
                            )
                        }
                    }
                }
            }
        }
    }
}
