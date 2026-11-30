package ceui.pixiv.wearos.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.animateOffsetAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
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
import androidx.compose.ui.input.pointer.PointerEventPass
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
import kotlin.math.abs
import kotlin.math.hypot
import kotlinx.coroutines.launch

/**
 * 纯黑全屏看图器：
 * - 顶部纯数字页码 + 底部对称 HD 原图/下载/关闭；
 * - 三星浏览器式四角斜向内划查看圆屏裁切角；
 * - 超长图（竖向条漫）自动铺满宽度从顶部起读，上下单指滑看、左右滑动仍可切页；
 * - 超宽图自动铺满高度，支持左右单指滑看全景；
 * - 双击定点放大 & 表冠翻页/缩放切换。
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

    var pagerScrollEnabled by remember { mutableStateOf(true) }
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
                userScrollEnabled = pagerScrollEnabled,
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
                    isActivePage = index == currentPage,
                    externalScaleDelta = if (index == currentPage) externalScaleDelta else 0f,
                    onConsumeScaleDelta = { externalScaleDelta = 0f },
                    onCornerSnapHaptic = haptic,
                    onPagerScrollAllowedChanged = { allowed ->
                        if (index == currentPage) {
                            pagerScrollEnabled = allowed
                        }
                    },
                    onSingleTap = { showChrome = !showChrome },
                )
            }

            // 顶部弧形区：纯数字页码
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

            // 底部弧形区：对称放置 HD 原图切换 / 下载 / 关闭按钮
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

private enum class CornerFocus {
    NONE, TOP_LEFT, TOP_RIGHT, BOTTOM_LEFT, BOTTOM_RIGHT
}

private enum class LongImageMode {
    NORMAL,
    TALL_STRIP, // 竖向超长图（条漫）：默认铺满宽度并置顶，上下单指滑看，左右滑切页
    WIDE_PANO,  // 横向超宽图：默认铺满高度并置左，支持左右单指滑看全景
}

@Composable
private fun ZoomablePage(
    model: Any?,
    targetSize: Int,
    isActivePage: Boolean,
    externalScaleDelta: Float,
    onConsumeScaleDelta: () -> Unit,
    onCornerSnapHaptic: () -> Unit,
    onPagerScrollAllowedChanged: (Boolean) -> Unit,
    onSingleTap: () -> Unit,
) {
    var targetScale by remember { mutableFloatStateOf(1f) }
    var targetOffset by remember { mutableStateOf(Offset.Zero) }
    var boxSize by remember { mutableStateOf(IntSize.Zero) }
    var imageSize by remember { mutableStateOf(IntSize.Zero) }
    var activeCorner by remember { mutableStateOf(CornerFocus.NONE) }
    var animateSnap by remember { mutableStateOf(false) }
    var initializedAutoFit by remember { mutableStateOf(false) }

    val longMode = remember(imageSize, boxSize) {
        if (imageSize.width <= 0 || imageSize.height <= 0 || boxSize.width <= 0 || boxSize.height <= 0) {
            LongImageMode.NORMAL
        } else {
            val imgRatio = imageSize.height.toFloat() / imageSize.width.toFloat()
            when {
                imgRatio >= 1.85f -> LongImageMode.TALL_STRIP
                (1f / imgRatio) >= 1.85f -> LongImageMode.WIDE_PANO
                else -> LongImageMode.NORMAL
            }
        }
    }

    // 计算初始适配倍率与起点偏移：长图自动铺满宽度从顶部起读，宽图自动铺满高度从左侧起读
    fun computeInitialFit(): Pair<Float, Offset> {
        if (imageSize.width <= 0 || imageSize.height <= 0 || boxSize.width <= 0 || boxSize.height <= 0) {
            return 1f to Offset.Zero
        }
        val bw = boxSize.width.toFloat()
        val bh = boxSize.height.toFloat()
        val iw = imageSize.width.toFloat()
        val ih = imageSize.height.toFloat()
        val fitScale = minOf(bw / iw, bh / ih)
        val renderedW = iw * fitScale
        val renderedH = ih * fitScale

        return when (longMode) {
            LongImageMode.TALL_STRIP -> {
                val s = (bw / renderedW).coerceIn(1.2f, 3.6f)
                val maxY = ((renderedH * s) - bh).coerceAtLeast(0f) / 2f
                s to Offset(0f, maxY) // 从长图最顶部开始阅读
            }
            LongImageMode.WIDE_PANO -> {
                val s = (bh / renderedH).coerceIn(1.2f, 3.6f)
                val maxX = ((renderedW * s) - bw).coerceAtLeast(0f) / 2f
                s to Offset(maxX, 0f) // 从全景图最左侧开始阅读
            }
            LongImageMode.NORMAL -> 1f to Offset.Zero
        }
    }

    LaunchedEffect(imageSize, boxSize) {
        if (!initializedAutoFit && imageSize.width > 0 && boxSize.width > 0) {
            initializedAutoFit = true
            val (initS, initOff) = computeInitialFit()
            targetScale = initS
            targetOffset = initOff
        }
    }

    // 决定是否允许外层 HorizontalPager 左右翻页：
    // 1. 普通图未放大（1.0x）时允许左右翻页；
    // 2. 竖向长图（TALL_STRIP）在默认铺宽浏览态下，上下滑动看长图，左右滑动依然放行给 Pager 切页！
    LaunchedEffect(isActivePage, targetScale, longMode) {
        if (isActivePage) {
            val (baseS, _) = computeInitialFit()
            val canPage = when (longMode) {
                LongImageMode.NORMAL -> targetScale <= 1.02f
                LongImageMode.TALL_STRIP -> abs(targetScale - baseS) <= 0.05f
                LongImageMode.WIDE_PANO -> targetScale <= 1.02f
            }
            onPagerScrollAllowedChanged(canPage)
        }
    }

    val animScale by animateFloatAsState(
        targetValue = targetScale,
        animationSpec = spring(dampingRatio = 0.85f, stiffness = 420f),
        label = "viewer-scale",
    )
    val animOffset by animateOffsetAsState(
        targetValue = targetOffset,
        animationSpec = spring(dampingRatio = 0.85f, stiffness = 420f),
        label = "viewer-offset",
    )

    val displayScale = if (animateSnap) animScale else targetScale
    val displayOffset = if (animateSnap) animOffset else targetOffset

    LaunchedEffect(externalScaleDelta) {
        if (externalScaleDelta != 0f) {
            animateSnap = false
            activeCorner = CornerFocus.NONE
            val next = (targetScale + externalScaleDelta * 0.004f).coerceIn(1f, 4.5f)
            targetScale = next
            targetOffset = if (next <= 1.001f) Offset.Zero else clampOffset(targetOffset, next, boxSize, imageSize)
            onConsumeScaleDelta()
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .onSizeChanged { boxSize = it }
            // 1. 三星浏览器式四角边缘斜向内划手势
            .pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                    val w = size.width.toFloat().coerceAtLeast(1f)
                    val h = size.height.toFloat().coerceAtLeast(1f)
                    val cx = w / 2f
                    val cy = h / 2f
                    val radius = minOf(cx, cy)

                    val startX = down.position.x
                    val startY = down.position.y
                    val distFromCenter = hypot(startX - cx, startY - cy)

                    val inOuterRing = distFromCenter >= radius * 0.68f
                    val dxRatio = abs(startX - cx) / radius
                    val dyRatio = abs(startY - cy) / radius
                    val inCornerQuadrant = inOuterRing && dxRatio > 0.34f && dyRatio > 0.34f

                    if (inCornerQuadrant) {
                        val candidateCorner = when {
                            startX < cx && startY < cy -> CornerFocus.TOP_LEFT
                            startX >= cx && startY < cy -> CornerFocus.TOP_RIGHT
                            startX < cx && startY >= cy -> CornerFocus.BOTTOM_LEFT
                            else -> CornerFocus.BOTTOM_RIGHT
                        }
                        var triggered = false
                        while (true) {
                            val event = awaitPointerEvent(pass = PointerEventPass.Initial)
                            val pressed = event.changes.filter { it.pressed }
                            if (pressed.isEmpty() || pressed.size >= 2) break
                            val cur = pressed.first().position
                            val curDist = hypot(cur.x - cx, cur.y - cy)
                            val swipeInward = distFromCenter - curDist
                            if (!triggered && swipeInward > 28f) {
                                triggered = true
                                animateSnap = true
                                onCornerSnapHaptic()
                                if (activeCorner == candidateCorner) {
                                    activeCorner = CornerFocus.NONE
                                    val (initS, initOff) = computeInitialFit()
                                    targetScale = initS
                                    targetOffset = initOff
                                } else {
                                    activeCorner = candidateCorner
                                    val cornerScale = maxOf(2.1f, targetScale)
                                    val raw = when (candidateCorner) {
                                        CornerFocus.TOP_LEFT -> Offset(w * cornerScale, h * cornerScale)
                                        CornerFocus.TOP_RIGHT -> Offset(-w * cornerScale, h * cornerScale)
                                        CornerFocus.BOTTOM_LEFT -> Offset(w * cornerScale, -h * cornerScale)
                                        CornerFocus.BOTTOM_RIGHT -> Offset(-w * cornerScale, -h * cornerScale)
                                        CornerFocus.NONE -> Offset.Zero
                                    }
                                    targetScale = cornerScale
                                    targetOffset = clampOffset(raw, cornerScale, boxSize, imageSize)
                                }
                                event.changes.forEach { it.consume() }
                                break
                            }
                        }
                    }
                }
            }
            // 2. 双指捏合缩放 & 单指智能拖拽（竖向长图在铺宽态下只吃纵向拖拽，把横向拖拽留给 Pager 翻页！）
            .pointerInput(longMode, imageSize) {
                awaitEachGesture {
                    while (true) {
                        val event = awaitPointerEvent()
                        val pressed = event.changes.count { it.pressed }
                        if (pressed == 0) break
                        if (pressed >= 2) {
                            animateSnap = false
                            activeCorner = CornerFocus.NONE
                            val next = (targetScale * event.calculateZoom()).coerceIn(1f, 4.5f)
                            targetScale = next
                            targetOffset = clampOffset(targetOffset + event.calculatePan(), next, boxSize, imageSize)
                            event.changes.forEach { change -> change.consume() }
                        } else if (targetScale > 1.001f) {
                            val change = event.changes.first()
                            val delta = change.positionChange()
                            val (baseS, _) = computeInitialFit()
                            val isTallDefaultFit = longMode == LongImageMode.TALL_STRIP && abs(targetScale - baseS) <= 0.05f

                            if (isTallDefaultFit) {
                                // 竖向长图默认铺宽态：纵向大于横向时自己消费上下滑动看长图；横向大于纵向时放行给外层左右翻页
                                if (abs(delta.y) >= abs(delta.x)) {
                                    animateSnap = false
                                    targetOffset = clampOffset(
                                        targetOffset + Offset(0f, delta.y),
                                        targetScale,
                                        boxSize,
                                        imageSize,
                                    )
                                    change.consume()
                                }
                            } else {
                                animateSnap = false
                                targetOffset = clampOffset(
                                    targetOffset + delta,
                                    targetScale,
                                    boxSize,
                                    imageSize,
                                )
                                change.consume()
                            }
                        }
                    }
                }
            }
            // 3. 单击显隐栏位 & 双击定点放大 / 恢复初始适配态
            .pointerInput(longMode, imageSize) {
                detectTapGestures(
                    onTap = { onSingleTap() },
                    onDoubleTap = { tapOffset ->
                        animateSnap = true
                        activeCorner = CornerFocus.NONE
                        val (baseS, baseOff) = computeInitialFit()
                        if (targetScale > baseS + 0.25f) {
                            targetScale = baseS
                            targetOffset = baseOff
                        } else {
                            val nextScale = maxOf(2.4f, baseS * 1.8f).coerceAtMost(4.5f)
                            val cx = boxSize.width / 2f
                            val cy = boxSize.height / 2f
                            val rawOffset = Offset(
                                x = targetOffset.x + (cx - tapOffset.x) * (nextScale / targetScale - 1f),
                                y = targetOffset.y + (cy - tapOffset.y) * (nextScale / targetScale - 1f),
                            )
                            targetScale = nextScale
                            targetOffset = clampOffset(rawOffset, nextScale, boxSize, imageSize)
                        }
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
                    scaleX = displayScale
                    scaleY = displayScale
                    translationX = displayOffset.x
                    translationY = displayOffset.y
                },
            contentScale = ContentScale.Fit,
            targetSize = targetSize,
            onImageLoaded = { w, h ->
                imageSize = IntSize(w, h)
            },
        )
    }
}

private fun clampOffset(offset: Offset, scale: Float, box: IntSize, img: IntSize): Offset {
    if (box.width <= 0 || box.height <= 0) return Offset.Zero
    val bw = box.width.toFloat()
    val bh = box.height.toFloat()
    val (renderedW, renderedH) = if (img.width > 0 && img.height > 0) {
        val fit = minOf(bw / img.width, bh / img.height)
        (img.width * fit * scale) to (img.height * fit * scale)
    } else {
        (bw * scale) to (bh * scale)
    }
    val maxX = ((renderedW - bw) / 2f).coerceAtLeast(0f)
    val maxY = ((renderedH - bh) / 2f).coerceAtLeast(0f)
    return Offset(
        x = offset.x.coerceIn(-maxX, maxX),
        y = offset.y.coerceIn(-maxY, maxY),
    )
}
