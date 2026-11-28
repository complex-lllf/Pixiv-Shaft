package ceui.pixiv.wearos.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Person
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.wear.compose.material3.AppScaffold
import androidx.wear.compose.material3.FilledTonalIconButton
import androidx.wear.compose.material3.Icon
import androidx.wear.compose.material3.IconButtonDefaults
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.Text
import ceui.lisa.utils.GlideUtil
import ceui.lisa.utils.Params
import ceui.pixiv.actions.PixivActions
import ceui.pixiv.api.model.Illust

/**
 * 作品详情 —— 全屏图 + 底部官方 [FilledTonalIconButton] 操作区。
 *
 * <p>多图用 foundation 的 [HorizontalPager] 左右翻页（手表上左右滑就是翻页），
 * 图片仍然走 Glide（带 pixiv 的 Referer 头）。
 */
@Composable
fun DetailScreen(
    illust: Illust,
    onBack: () -> Unit,
) {
    val pages = remember(illust.id) {
        val count = if (illust.page_count > 0) illust.page_count else 1
        (0 until count).map { index -> GlideUtil.getLargeImage(illust, index) }
    }
    var bookmarked by remember(illust.id) { mutableStateOf(illust.isBookmarked) }
    var followed by remember(illust.id) { mutableStateOf(illust.user?.is_followed == true) }
    val pagerState = rememberPagerState(pageCount = { pages.size })

    AppScaffold {
        Box(modifier = Modifier.fillMaxSize()) {
            HorizontalPager(state = pagerState, modifier = Modifier.fillMaxSize()) { index ->
                GlideImage(model = pages[index], modifier = Modifier.fillMaxSize())
            }

            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            0f to Color.Black.copy(alpha = 0.55f),
                            0.4f to Color.Transparent,
                            0.65f to Color.Transparent,
                            1f to Color.Black.copy(alpha = 0.88f),
                        ),
                    ),
            )

            Column(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .padding(start = 20.dp, end = 20.dp, bottom = 18.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    text = illust.title.orEmpty(),
                    style = MaterialTheme.typography.titleSmall,
                    color = Color.White,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center,
                )
                Text(
                    text = illust.user?.name.orEmpty() + " · " + pages.size + "P",
                    style = MaterialTheme.typography.bodyExtraSmall,
                    color = Color.White.copy(alpha = 0.75f),
                    maxLines = 1,
                    modifier = Modifier.padding(top = 2.dp),
                )

                Row(
                    modifier = Modifier.padding(top = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    FilledTonalIconButton(
                        onClick = {
                            val next = !bookmarked
                            bookmarked = next
                            runCatching {
                                PixivActions.setIllustBookmark(illust, next)
                            }.onFailure { bookmarked = !next }
                        },
                        colors = if (bookmarked) {
                            IconButtonDefaults.filledIconButtonColors()
                        } else {
                            IconButtonDefaults.filledTonalIconButtonColors()
                        },
                    ) {
                        Icon(Icons.Filled.Favorite, contentDescription = "收藏")
                    }

                    val userId = illust.user?.id ?: 0L
                    FilledTonalIconButton(
                        onClick = {
                            if (userId > 0L) {
                                val next = !followed
                                followed = next
                                runCatching {
                                    PixivActions.setUserFollow(userId, next, Params.TYPE_PUBLIC)
                                }.onFailure { followed = !next }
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
            }
        }
    }
}
