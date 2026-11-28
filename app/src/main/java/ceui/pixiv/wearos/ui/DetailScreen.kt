package ceui.pixiv.wearos.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Person
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.wear.compose.material3.AppScaffold
import androidx.wear.compose.material3.Card
import androidx.wear.compose.material3.CardDefaults
import androidx.wear.compose.material3.CompactButton
import androidx.wear.compose.material3.FilledTonalIconButton
import androidx.wear.compose.material3.Icon
import androidx.wear.compose.material3.IconButtonDefaults
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.Text
import ceui.lisa.utils.GlideUtil
import ceui.lisa.utils.Params
import ceui.pixiv.actions.PixivActions
import ceui.pixiv.api.Client
import ceui.pixiv.api.model.Illust

/**
 * 作品详情：整块封面 + 底部信息与操作。
 *
 * <p>进页面时补一次 `/v1/illust/detail`：列表给的是精简 bean，多图作品的 `meta_pages` 常常是
 * 空的，不补这一步，点进看图页只会重复看到封面同一张图（"只能看第一张"就是它）。
 */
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
    var detail by remember(illust.id) { mutableStateOf(illust) }
    var bookmarked by remember(illust.id) { mutableStateOf(illust.isBookmarked) }
    var followed by remember(illust.id) { mutableStateOf(illust.user?.is_followed == true) }
    val tags = remember(detail.id) { detail.tags?.mapNotNull { it?.name }?.take(5).orEmpty() }

    LaunchedEffect(illust.id) {
        runCatching { Client.appApi.getIllust(illust.id) }
            .onSuccess { response ->
                response.illust?.let { full ->
                    detail = full
                    bookmarked = full.isBookmarked
                    followed = full.user?.is_followed == true
                }
            }
    }

    val pageCount = if (detail.page_count > 0) detail.page_count else 1

    AppScaffold {
        Box(modifier = Modifier.fillMaxSize()) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .clickable { onOpenViewer(detail) },
            ) {
                WatchImage(
                    model = GlideUtil.getLargeImage(detail, 0),
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Crop,
                    targetSize = 1024,
                )
            }

            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            0f to Color.Black.copy(alpha = 0.5f),
                            0.22f to Color.Transparent,
                            0.4f to Color.Transparent,
                            0.58f to Color.Black.copy(alpha = 0.72f),
                            1f to Color.Black.copy(alpha = 0.96f),
                        ),
                    ),
            )

            if (pageCount > 1) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .padding(top = 26.dp)
                        .background(
                            color = MaterialTheme.colorScheme.surfaceContainerHigh,
                            shape = CircleShape,
                        )
                        .padding(horizontal = 12.dp, vertical = 3.dp),
                ) {
                    Text(
                        text = "${pageCount}P · 点图看大图",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }
            }

            Column(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .padding(start = 16.dp, end = 16.dp, bottom = 10.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    text = detail.title.orEmpty(),
                    style = MaterialTheme.typography.titleSmall.copy(
                        shadow = Shadow(
                            color = Color.Black,
                            offset = Offset(0f, 1f),
                            blurRadius = 6f,
                        ),
                    ),
                    color = Color.White,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center,
                )
                Row(
                    modifier = Modifier
                        .padding(top = 2.dp)
                        .clickable {
                            val id = detail.user?.id ?: 0L
                            if (id > 0L) {
                                onOpenArtist(id)
                            }
                        },
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    detail.user?.let { author ->
                        WatchImage(
                            model = GlideUtil.getHead(author),
                            modifier = Modifier
                                .size(16.dp)
                                .clip(CircleShape),
                            targetSize = 96,
                        )
                    }
                    Text(
                        text = detail.user?.name.orEmpty() + " · " + pageCount + "P",
                        style = MaterialTheme.typography.bodyExtraSmall.copy(
                            shadow = Shadow(
                                color = Color.Black,
                                offset = Offset(0f, 1f),
                                blurRadius = 5f,
                            ),
                        ),
                        color = Color.White.copy(alpha = 0.9f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                if (tags.isNotEmpty()) {
                    Row(
                        modifier = Modifier
                            .padding(top = 4.dp)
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

                Row(
                    modifier = Modifier.padding(top = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    FilledTonalIconButton(
                        onClick = {
                            val next = !bookmarked
                            bookmarked = next
                            runCatching { PixivActions.setIllustBookmark(detail, next) }
                                .onSuccess {
                                    WatchToastBus.show(if (next) "已收藏" else "已取消收藏")
                                }
                                .onFailure {
                                    bookmarked = !next
                                    WatchToastBus.show("操作失败")
                                }
                        },
                        colors = if (bookmarked) {
                            IconButtonDefaults.filledIconButtonColors()
                        } else {
                            IconButtonDefaults.filledTonalIconButtonColors()
                        },
                    ) {
                        Icon(Icons.Filled.Favorite, contentDescription = "收藏")
                    }

                    val userId = detail.user?.id ?: 0L
                    FilledTonalIconButton(
                        onClick = {
                            if (userId > 0L) {
                                val next = !followed
                                followed = next
                                runCatching {
                                    PixivActions.setUserFollow(userId, next, Params.TYPE_PUBLIC)
                                }.onSuccess {
                                    WatchToastBus.show(if (next) "已关注画师" else "已取消关注")
                                }.onFailure {
                                    followed = !next
                                    WatchToastBus.show("操作失败")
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

                    FilledTonalIconButton(onClick = onBack) {
                        Icon(Icons.Filled.Close, contentDescription = "返回")
                    }
                }

                Row(
                    modifier = Modifier.padding(top = 2.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    CompactButton(onClick = onOpenRelated, label = { Text("相关") })
                    val seriesId = detail.series?.id ?: 0L
                    if (seriesId > 0L) {
                        CompactButton(
                            onClick = { onOpenSeries(seriesId) },
                            label = { Text("系列") },
                        )
                    }
                }
            }
        }
    }
}
