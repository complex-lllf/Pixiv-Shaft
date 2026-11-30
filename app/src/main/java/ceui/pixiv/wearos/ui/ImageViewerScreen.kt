package ceui.pixiv.wearos.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Download
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.rotary.onRotaryScrollEvent
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.wear.compose.material3.AppScaffold
import androidx.wear.compose.material3.ButtonDefaults
import androidx.wear.compose.material3.CompactButton
import androidx.wear.compose.material3.FilledTonalIconButton
import androidx.wear.compose.material3.Icon
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.Text
import ceui.lisa.utils.GlideUtil
import ceui.pixiv.api.model.Illust
import ceui.pixiv.wearos.WatchDownloader
import ceui.pixiv.wearos.WatchPrefs
import kotlinx.coroutines.launch

/**
 * 纯黑全屏看图器（圆表上下对称悬浮布局 + HD 原图切换 + 表冠翻页/缩放可选）。
 */
@Composable
fun ImageViewerScreen(
    illust: Illust,
    onBack: () -> Unit,
) {
    val count = if (illust.page_count > 0) illust.page_count else 1
    val standardPages = remember(illust.id) {
        (0 until count).map { index -> GlideUtil.getLargeImage(illust, index) }
    }
    val hdEnabledPages = remember(illust.id) { mutableStateMapOf<Int, Boolean>() }

    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val haptic = rememberRefreshHaptic()
    val pagerState = rememberPagerState(pageCount = { count })
    val focusRequester = remember { FocusRequester() }

    var zoomed by remember { mutableStateOf(false) }
    var showChrome by remember { mutableStateOf(true) }
    var saving by remember { mutableStateOf(false) }
    var rotaryAccum by remember { mutableFloatStateOf(0f) }
    var externalScaleDelta by remember { mutableFloatStateOf(0f) }
    val crownZoomMode = remember { WatchPrefs.viewerCrownZoom }

    LaunchedEffect(Unit) {
        runCatching { focusRequester.requestFocus() }
    }

    val currentPage = pagerState.currentPage
    val isCurrentHd = hdEnabledPages[currentPage] == true

    AppScaffold(timeText = {}) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black)
                .focusRequester(focusRequester)
                .focusable()
                .onRotaryScrollEvent { event ->
                    val delta = event.verticalScrollPixels
                    if (crownZoomMode) {
                        externalScaleDelta += delta
                    } else {
                        rotaryAccum += delta
                        val threshold = 48f
                        if (rotaryAccum >= threshold) {
                            rotaryAccum = 0f
                            if (pagerState.currentPage < count - 1) {
                                haptic()
                                scope.launch {
                                    pagerState.animateScrollToPage(pagerState.currentPage + 1)
                                }
                            }
                        } else if (rotaryAccum <= -threshold) {
                            rotaryAccum = 0f
                            if (pagerState.currentPage > 0) {
                                haptic()
                                scope.launch {
                                    pagerState.animateScrollToPage(pagerState.currentPage - 1)
                                }
                            }
                        }
                    }
                    true
                },
        ) {
            HorizontalPager(
                state = pagerState,
                modifier = Modifier.fillMaxSize(),
                userScrollEnabled = !zoomed,
            ) { index ->
                val useHd = hdEnabledPages[index] == true
                val model = if (useHd) {
                    resolveOriginalModel(illust, index) ?: standardPages[index]
                } else {
                    standardPages[index]
                }
                ZoomablePage(
                    model = model,
                    targetSize = if (useHd) 2048 else 1024,
                    externalScaleDelta = if (index == currentPage) externalScaleDelta else 0f,
                    onConsumeScaleDelta = { externalScaleDelta = 0f },
                    onZoomChanged = { value -> zoomed = value },
                    onSingleTap = { showChrome = !showChrome },
                )
            }

            // 顶部弧形区：仅保留轻量阴影纯数字页码，彻底避免与顶部按钮挤压
            AnimatedVisibility(
                visible = showChrome && count > 1,
                enter = fadeIn(),
                exit = fadeOut(),
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = 14.dp),
            ) {
                Text(
                    text = "${currentPage + 1} / $count",
                    style = MaterialTheme.typography.labelMedium.copy(
                        fontWeight = FontWeight.SemiBold,
                        shadow = Shadow(
                            color = Color.Black.copy(alpha = 0.85f),
                            offset = Offset(0f, 1f),
                            blurRadius = 4f,
                        ),
                    ),
                    color = Color.White.copy(alpha = 0.92f),
                )
            }

            // 底部弧形区：对称放置 HD 原图切换 / 下载 / 关闭按钮，符合单手拇指热区
            AnimatedVisibility(
                visible = showChrome,
                enter = fadeIn(),
                exit = fadeOut(),
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .padding(bottom = 16.dp, start = 28.dp, end = 28.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    CompactButton(
                        onClick = {
                            val next = !isCurrentHd
                            hdEnabledPages[currentPage] = next
                            WatchToastBus.show(if (next) "正在加载原图 (HD)" else "已切回标准画质")
                        },
                        colors = if (isCurrentHd) {
                            ButtonDefaults.buttonColors()
                        } else {
                            ButtonDefaults.filledTonalButtonColors()
                        },
                        label = { Text("HD") },
                    )

                    FilledTonalIconButton(
                        onClick = {
                            if (!saving) {
                                saving = true
                                scope.launch {
                                    WatchDownloader.saveIllust(
                                        context = context,
                                        illust = illust,
                                        pageIndex = currentPage,
                                    )
                                    saving = false
                                }
                            }
                        },
                        modifier = Modifier.size(38.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Download,
                            contentDescription = "保存当前页",
                            modifier = Modifier.size(18.dp),
                        )
                    }

                    FilledTonalIconButton(
                        onClick = onBack,
                        modifier = Modifier.size(38.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Close,
                            contentDescription = "关闭",
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
            }
        }
    }
}

private fun resolveOriginalModel(illust: Illust, index: Int): Any? {
    val rawUrl = if (illust.page_count <= 1) {
        illust.meta_single_page?.original_image_url
    } else {
        illust.meta_pages?.getOrNull(index)?.image_urls?.original
    }
    return rawUrl?.takeIf { it.isNotBlank() }?.let { GlideUtil.getUrl(it) }
}

@Composable
private fun ZoomablePage(
    model: Any?,
    targetSize: Int,
    externalScaleDelta: Float,
    onConsumeScaleDelta: () -> Unit,
    onZoomChanged: (Boolean) -> Unit,
    onSingleTap: () -> Unit,
) {
    var scale by remember { mutableFloatStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }
    var boxSize by remember { mutableStateOf(IntSize.Zero) }

    LaunchedEffect(externalScaleDelta) {
        if (externalScaleDelta != 0f) {
            val next = (scale + externalScaleDelta * 0.004f).coerceIn(1f, 4f)
            scale = next
            if (next <= 1.001f) {
                offset = Offset.Zero
            } else {
                offset = clampOffset(offset, next, boxSize)
            }
            onZoomChanged(next > 1.001f)
            onConsumeScaleDelta()
        }
    }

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
            targetSize = targetSize,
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
