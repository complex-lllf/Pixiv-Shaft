@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
package ceui.pixiv.wearos.ui
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.combinedClickable

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.platform.ViewConfiguration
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.wear.compose.material3.Card
import androidx.wear.compose.material3.CardDefaults
import androidx.wear.compose.material3.Icon
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.Text
import ceui.lisa.utils.GlideUtil
import ceui.pixiv.api.model.Illust
import com.bumptech.glide.Glide
import com.bumptech.glide.load.DecodeFormat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * 手表端公共 UI 积木 —— 全部由 Wear M3 官方组件拼，不出现自绘背景。
 */

/**
 * 用 Glide 把图取成 [ImageBitmap]，再用 Compose 的 [Image] 画。
 *
 * <p>两个理由：<br>
 * 1. 站内图片必须带 pixiv 的 Referer / UA 头（[GlideUtil] 已经把 header 塞进
 * [com.bumptech.glide.load.model.GlideUrl]），换图片库就得把 header、缓存、代理链重抄一遍；<br>
 * 2. 只有 Compose 自己画的位图才能被 `Modifier.clip(shape)` **可靠**裁成卡片的圆角 ——
 * 之前用 `AndroidView` 塞 ImageView，卡片形状裁不住它，圆表上就成了一块方图。
 */
@Composable
fun rememberWatchImage(model: Any?, targetSize: Int = 512): ImageBitmap? {
    val context = LocalContext.current
    var image by remember(model, targetSize) { mutableStateOf<ImageBitmap?>(null) }
    LaunchedEffect(model, targetSize) {
        if (model == null) {
            image = null
            return@LaunchedEffect
        }
        image = withContext(Dispatchers.IO) {
            runCatching {
                Glide.with(context.applicationContext)
                    .asBitmap()
                    .format(DecodeFormat.PREFER_RGB_565)
                    .load(model)
                    .override(targetSize, targetSize)
                    .submit()
                    .get()
                    .asImageBitmap()
            }.getOrNull()
        }
    }
    return image
}

/** 圆角/圆形图片统一入口：加载中先用容器色占位，避免列表跳动。 */
@Composable
fun WatchImage(
    model: Any?,
    modifier: Modifier = Modifier,
    contentScale: ContentScale = ContentScale.Crop,
    targetSize: Int = 512,
    onImageLoaded: ((width: Int, height: Int) -> Unit)? = null,
) {
    val image = rememberWatchImage(model, targetSize)
    LaunchedEffect(image) {
        if (image != null) {
            onImageLoaded?.invoke(image.width, image.height)
        }
    }
    if (image != null) {
        Image(
            bitmap = image,
            contentDescription = null,
            contentScale = contentScale,
            modifier = modifier,
        )
    } else {
        Box(
            modifier = modifier.background(MaterialTheme.colorScheme.surfaceContainerHigh),
        )
    }
}


object WatchBookmarkStore {
    val states = androidx.compose.runtime.mutableStateMapOf<Long, Boolean>()
    fun isBookmarked(illust: Illust): Boolean = states[illust.id] ?: illust.isBookmarked
    fun update(id: Long, bookmarked: Boolean) { states[id] = bookmarked }
}

/**
 * 列表里的作品卡：大圆角胶囊图 + 右上多图角标 + 底部渐变标题与画师名。
 */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
fun IllustCard(
    illust: Illust,
    onClick: () -> Unit,
) {
    val haptic = rememberRefreshHaptic()
    val shape = RoundedCornerShape(16.dp)
    val bookmarked = WatchBookmarkStore.isBookmarked(illust)
    val vc = LocalViewConfiguration.current
    val fastVc = remember(vc) {
        object : ViewConfiguration by vc {
            override val doubleTapTimeoutMillis: Long = 150L
        }
    }
    CompositionLocalProvider(LocalViewConfiguration provides fastVc) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(
                MaterialTheme.colorScheme.surfaceContainerHigh,
                shape,
            )
            .border(
                if (bookmarked) 1.5.dp else 1.dp,
                if (bookmarked) MaterialTheme.colorScheme.primary
                else MaterialTheme.colorScheme.outlineVariant,
                shape,
            )
            .pointerInput(illust.id) {
                detectTapGestures(
                    onTap = { onClick() },
                    onDoubleTap = {
                        haptic()
                        val next = !WatchBookmarkStore.isBookmarked(illust)
                        WatchBookmarkStore.update(illust.id, next)
                        runCatching {
                            ceui.pixiv.actions.PixivActions
                                .setIllustBookmark(
                                    illust.copy(is_bookmarked = !next),
                                    next,
                                    ceui.lisa.utils.Params.TYPE_PUBLIC,
                                )
                        }.onSuccess {
                            WatchToastBus.show(
                                if (next) "已加入公开收藏"
                                else "已取消收藏"
                            )
                        }.onFailure {
                            WatchBookmarkStore.update(illust.id, !next)
                            WatchToastBus.show(
                                "收藏操作失败，请稍后重试"
                            )
                        }
                    },
                )
            },
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(138.dp),
        ) {
            WatchImage(
                model = if (WatchUiFlags.useLargeThumb) {
                    GlideUtil.getLargeImage(illust, 0)
                } else {
                    GlideUtil.getMediumImg(illust)
                },
                modifier = Modifier
                    .fillMaxSize()
                    .clip(shape),
            )
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .clip(shape)
                    .background(
                        Brush.verticalGradient(
                            0.35f to Color.Transparent,
                            0.72f to Color.Black.copy(alpha = 0.65f),
                            1f to Color.Black.copy(alpha = 0.92f),
                        ),
                    ),
            )
            Row(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(top = 8.dp, end = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val bookmarks = illust.total_bookmarks ?: 0
                if (bookmarks > 0) {
                    Row(
                        modifier = Modifier
                            .background(
                                color = Color.Black.copy(alpha = 0.62f),
                                shape = CircleShape,
                            )
                            .padding(horizontal = 7.dp, vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Favorite,
                            contentDescription = null,
                            tint = if (bookmarked) {
                                Color(0xFFFF5E8E)
                            } else {
                                MaterialTheme.colorScheme.primary
                            },
                            modifier = Modifier.size(10.dp),
                        )
                        Text(
                            text = formatCount(bookmarks),
                            style = MaterialTheme.typography.labelSmall,
                            color = Color.White,
                        )
                    }
                }
                if (illust.page_count > 1) {
                    Box(
                        modifier = Modifier
                            .background(
                                color = MaterialTheme.colorScheme.primaryContainer
                                    .copy(alpha = 0.90f),
                                shape = CircleShape,
                            )
                            .padding(horizontal = 7.dp, vertical = 2.dp),
                    ) {
                        Text(
                            text = "${illust.page_count}P",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                        )
                    }
                }
            }
            Column(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .padding(horizontal = 18.dp, vertical = 9.dp),
                horizontalAlignment = Alignment.Start,
            ) {
                Text(
                    text = illust.title.orEmpty(),
                    style = MaterialTheme.typography.titleSmall,
                    color = Color.White,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                val author = illust.user?.name.orEmpty()
                if (author.isNotEmpty()) {
                    Row(
                        modifier = Modifier.padding(top = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        illust.user?.let { user ->
                            WatchImage(
                                model = GlideUtil.getHead(user),
                                modifier = Modifier
                                    .size(14.dp)
                                    .clip(CircleShape)
                                    .border(
                                        0.5.dp,
                                        Color.White.copy(alpha = 0.4f),
                                        CircleShape,
                                    ),
                                targetSize = 64,
                            )
                        }
                        Text(
                            text = author,
                            style = MaterialTheme.typography.bodyExtraSmall,
                            color = MaterialTheme.colorScheme.secondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }
    }
}

/** 居中的一行状态文案（加载中 / 空列表 / 失败原因）。 */
@Composable
fun StatusText(text: String, modifier: Modifier = Modifier) {
    Text(
        text = text,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        textAlign = TextAlign.Center,
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 6.dp),
    )
}

/**
 * 手表上的输入框：官方 [Card] 当容器 + Compose 原生 [BasicTextField]。
 *
 * <p>Wear M3 没有 TextField 组件（手表上官方建议走语音/手机输入），所以容器用 M3 的 Card，
 * 里面放 foundation 的 BasicTextField —— 圆角、配色、字号仍然全部来自主题 token。
 *
 * @param imeActionSubmits 键盘上的「搜索 / 完成」是否顺便触发 [onSubmit]。搜索页要设成
 * `false`：键盘一收，输入框下面的「相关标签」才看得见、点得到，真正发请求交给页面上的
 * 搜索按钮（用户要求：输完先别搜，再点一下才搜）。
 */
@Composable
fun WatchTextField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    onSubmit: () -> Unit,
    modifier: Modifier = Modifier,
    imeActionSubmits: Boolean = true,
) {
    // 按 Gboard 上的「搜索」后必须把焦点清掉，否则键盘不会收起（用户实测的 bug）。
    val focusManager = LocalFocusManager.current

    Card(
        modifier = modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        ),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
    ) {
        BasicTextField(
            value = value,
            onValueChange = onValueChange,
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            textStyle = MaterialTheme.typography.bodyMedium.copy(
                color = MaterialTheme.colorScheme.onSurface,
            ),
            cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(
                onSearch = {
                    // 先收键盘，再由调用方决定要不要立刻发请求。
                    focusManager.clearFocus(force = true)
                    if (imeActionSubmits) onSubmit()
                },
                onDone = {
                    focusManager.clearFocus(force = true)
                    if (imeActionSubmits) onSubmit()
                },
            ),
            decorationBox = { innerTextField ->
                Box(contentAlignment = Alignment.CenterStart) {
                    if (value.isEmpty()) {
                        Text(
                            text = placeholder,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    innerTextField()
                }
            },
        )
    }
}

/** 收藏数缩写：12345 -> 1.2w，1234 -> 1.2k。 */
private fun formatCount(count: Int): String = when {
    count >= 10_000 -> String.format(java.util.Locale.US, "%.1fw", count / 10000f)
    count >= 1_000 -> String.format(java.util.Locale.US, "%.1fk", count / 1000f)
    else -> count.toString()
}
