package ceui.pixiv.wearos.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Download
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.wear.compose.material3.AppScaffold
import androidx.wear.compose.material3.Card
import androidx.wear.compose.material3.CardDefaults
import androidx.wear.compose.material3.FilledTonalIconButton
import androidx.wear.compose.material3.Icon
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.Text
import ceui.lisa.utils.GlideUtil
import ceui.pixiv.api.model.Illust
import ceui.pixiv.wearos.WatchDownloader
import kotlinx.coroutines.launch

/**
 * 纯黑全屏看图器。
 *
 * <p>双指捏合 1.0x–4.0x、任意方式放大后单指拖拽平移、双击 1.0x / 2.2x 切换、
 * 单击显隐顶部悬浮栏、多图左右翻页（放大期间暂停翻页，避免和拖拽抢手势）。
 */
@Composable
fun ImageViewerScreen(
    illust: Illust,
    onBack: () -> Unit,
) {
    // on Wear 上 getLargeImage 内部已经把每页降到 medium（省流量/省内存），
    // 设置里选「大图」时走 original 之外的同一入口即可，不需要第二个取图分支。
    val pages = remember(illust.id) {
        val count = if (illust.page_count > 0) illust.page_count else 1
        (0 until count).map { index -> GlideUtil.getLargeImage(illust, index) }
    }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val pagerState = rememberPagerState(pageCount = { pages.size })
    var zoomed by remember { mutableStateOf(false) }
    var showChrome by remember { mutableStateOf(true) }
    var saving by remember { mutableStateOf(false) }

    AppScaffold(timeText = {}) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black),
        ) {
            HorizontalPager(
                state = pagerState,
                modifier = Modifier.fillMaxSize(),
                userScrollEnabled = !zoomed,
            ) { index ->
                ZoomablePage(
                    model = pages[index],
                    onZoomChanged = { value -> zoomed = value },
                    onSingleTap = { showChrome = !showChrome },
                )
            }

            AnimatedVisibility(
                visible = showChrome,
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = 18.dp),
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    FilledTonalIconButton(onClick = onBack) {
                        Icon(Icons.Filled.Close, contentDescription = "返回")
                    }
                    FilledTonalIconButton(
                        onClick = {
                            if (!saving) {
                                saving = true
                                scope.launch {
                                    WatchDownloader.saveIllust(
                                        context = context,
                                        illust = illust,
                                        pageIndex = pagerState.currentPage,
                                    )
                                    saving = false
                                }
                            }
                        },
                    ) {
                        Icon(Icons.Filled.Download, contentDescription = "保存当前页")
                    }
                    if (pages.size > 1) {
                        Box(
                            modifier = Modifier
                                .background(
                                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                    shape = CircleShape,
                                )
                                .padding(horizontal = 12.dp, vertical = 3.dp),
                        ) {
                            Text(
                                text = "${pagerState.currentPage + 1} / ${pages.size}",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ZoomablePage(
    model: Any?,
    onZoomChanged: (Boolean) -> Unit,
    onSingleTap: () -> Unit,
) {
    var scale by remember { mutableFloatStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }
    var boxSize by remember { mutableStateOf(IntSize.Zero) }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .onSizeChanged { boxSize = it }
            .pointerInput(Unit) {
                awaitEachGesture {
                    while (true) {
                        val event = awaitPointerEvent()
                        val pressed = event.changes.count { it.pressed }
                        if (pressed == 0) {
                            break
                        }
                        if (pressed >= 2) {
                            val next = (scale * event.calculateZoom()).coerceIn(1f, 4f)
                            scale = next
                            offset = clampOffset(offset + event.calculatePan(), next, boxSize)
                            event.changes.forEach { change -> change.consume() }
                            onZoomChanged(next > 1.001f)
                        } else if (scale > 1.001f) {
                            offset = clampOffset(
                                offset + event.changes.first().positionChange(),
                                scale,
                                boxSize,
                            )
                            event.changes.forEach { change -> change.consume() }
                        }
                    }
                }
            }
            .pointerInput(Unit) {
                detectTapGestures(
                    onTap = { onSingleTap() },
                    onDoubleTap = {
                        scale = if (scale > 1.5f) 1f else 2.2f
                        offset = Offset.Zero
                        onZoomChanged(scale > 1.001f)
                    },
                )
            },
        contentAlignment = Alignment.Center,
    ) {
        WatchImage(
            model = model,
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    scaleX = scale
                    scaleY = scale
                    translationX = offset.x
                    translationY = offset.y
                },
            contentScale = ContentScale.Fit,
            targetSize = 1024,
        )
    }
}

private fun clampOffset(offset: Offset, scale: Float, box: IntSize): Offset {
    val maxX = (box.width * (scale - 1f)) / 2f
    val maxY = (box.height * (scale - 1f)) / 2f
    return Offset(
        x = offset.x.coerceIn(-maxX, maxX),
        y = offset.y.coerceIn(-maxY, maxY),
    )
}
