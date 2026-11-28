package ceui.pixiv.wearos.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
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
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.wear.compose.material3.Card
import androidx.wear.compose.material3.CardDefaults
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
) {
    val image = rememberWatchImage(model, targetSize)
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

/**
 * 列表里的作品卡：大圆角胶囊图 + 右上多图角标 + 底部渐变标题与画师名。
 */
@Composable
fun IllustCard(
    illust: Illust,
    onClick: () -> Unit,
) {
    val shape = CardDefaults.shape
    Card(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        ),
        contentPadding = PaddingValues(0.dp),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(116.dp),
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
                            0.40f to Color.Transparent,
                            1f to Color.Black.copy(alpha = 0.84f),
                        ),
                    ),
            )
            if (illust.page_count > 1) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(top = 8.dp, end = 12.dp)
                        .background(
                            color = Color.Black.copy(alpha = 0.62f),
                            shape = CircleShape,
                        )
                        .padding(horizontal = 7.dp, vertical = 2.dp),
                ) {
                    Text(
                        text = "${illust.page_count}P",
                        style = MaterialTheme.typography.labelSmall,
                        color = Color.White,
                    )
                }
            }
            Column(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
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
                    Text(
                        text = author,
                        style = MaterialTheme.typography.bodyExtraSmall,
                        color = Color.White.copy(alpha = 0.75f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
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
 */
@Composable
fun WatchTextField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    onSubmit: () -> Unit,
    modifier: Modifier = Modifier,
) {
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
            keyboardActions = KeyboardActions(onSearch = { onSubmit() }),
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
