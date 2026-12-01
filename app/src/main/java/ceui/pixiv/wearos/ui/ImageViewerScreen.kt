package ceui.pixiv.wearos.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.animateOffsetAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.rememberScrollableState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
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
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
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
import androidx.wear.compose.foundation.rememberActiveFocusRequester
import androidx.wear.compose.foundation.rotary.RotaryScrollableDefaults
import androidx.wear.compose.foundation.rotary.rotaryScrollable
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
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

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
    val focusRequester = rememberActiveFocusRequester()

    var pagerScrollEnabled by remember { mutableStateOf(true) }
    var isCurrentZoomed by remember { mutableStateOf(false) }
    var resetSignal by remember { mutableIntStateOf(0) }
    var showChrome by remember { mutableStateOf(true) }
    var saving by remember { mutableStateOf(false) }
    var rotaryAccum by remember { mutableFloatStateOf(0f) }
    var externalScaleDelta by remember { mutableFloatStateOf(0f) }
    val crownZoomMode = remember { WatchPrefs.viewerCrownZoom }

    val handleCrownDelta: (Float) -> Unit = { delta ->
        if (crownZoomMode) {
            externalScaleDelta -= delta
        } else {
            rotaryAccum -= delta
            val threshold = 56f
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
    }

    val rotaryProxyScrollState = rememberScrollableState { delta ->
        handleCrownDelta(-delta)
        delta
    }

    LaunchedEffect(Unit) {
        delay(80)
        runCatching { focusRequester.requestFocus() }
    }

    val currentPage = pagerState.currentPage
    val isCurrentHd = hdEnabledPages[currentPage] == true

    AppScaffold(timeText = {}) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black)
                .rotaryScrollable(
                    behavior = RotaryScrollableDefaults.behavior(scrollableState = rotaryProxyScrollState),
                    focusRequester = focusRequester,
                )
                .onRotaryScrollEvent { event ->
                    handleCrownDelta(event.verticalScrollPixels)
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
                if (illust.isGif() && index == 0) {
                    UgoiraPlayerPage(
                        illust = illust,
                        fallbackModel = model,
                        onSingleTap = { showChrome = !showChrome },
                    )
                } else {
                    ZoomablePage(
                        model = model,
                        targetSize = if (useHd) 2048 else 1024,
                        isActivePage = index == currentPage,
                        resetSignal = if (index == currentPage) resetSignal else 0,
                        externalScaleDelta = if (index == currentPage) externalScaleDelta else 0f,
                        onConsumeScaleDelta = { externalScaleDelta = 0f },
                        onCornerSnapHaptic = haptic,
                        onPagerScrollAllowedChanged = { allowed ->
                            if (index == currentPage) {
                                pagerScrollEnabled = allowed
                            }
                        },
                        onZoomedStateChanged = { zoomed ->
                            if (index == currentPage) {
                                isCurrentZoomed = zoomed
                            }
                        },
                        onSingleTap = { showChrome = !showChrome },
                    )
                }
            }

            AnimatedVisibility(
                visible = (showChrome && count > 1) || isCurrentZoomed,
                enter = fadeIn(),
                exit = fadeOut(),
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = 12.dp),
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (showChrome && count > 1) {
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
                    if (isCurrentZoomed) {
                        Box(
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(Color.Black.copy(alpha = 0.62f))
                                .clickable {
                                    haptic()
                                    resetSignal++
                                }
                                .padding(horizontal = 8.dp, vertical = 2.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = "1x",
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }
                    }
                }
            }

            if (!showChrome) {
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .height(44.dp)
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                        ) {
                            showChrome = true
                        },
                )
            }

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
                            resetSignal++
                            WatchToastBus.show(if (next) "加载原图 (HD) 并复位" else "切回标准画质并复位")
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
    TALL_STRIP,
    WIDE_PANO,
}

@Composable
private fun ZoomablePage(
    model: Any?,
    targetSize: Int,
    isActivePage: Boolean,
    resetSignal: Int,
    externalScaleDelta: Float,
    onConsumeScaleDelta: () -> Unit,
    onCornerSnapHaptic: () -> Unit,
    onPagerScrollAllowedChanged: (Boolean) -> Unit,
    onZoomedStateChanged: (Boolean) -> Unit,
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
                s to Offset(0f, maxY)
            }
            LongImageMode.WIDE_PANO -> {
                val s = (bh / renderedH).coerceIn(1.2f, 3.6f)
                val maxX = ((renderedW * s) - bw).coerceAtLeast(0f) / 2f
                s to Offset(maxX, 0f)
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

    LaunchedEffect(resetSignal) {
        if (resetSignal > 0) {
            animateSnap = true
            activeCorner = CornerFocus.NONE
            val (initS, initOff) = computeInitialFit()
            targetScale = initS
            targetOffset = initOff
        }
    }

    LaunchedEffect(isActivePage, targetScale, longMode) {
        if (isActivePage) {
            val (baseS, _) = computeInitialFit()
            val canPage = when (longMode) {
                LongImageMode.NORMAL -> targetScale <= 1.02f
                LongImageMode.TALL_STRIP -> abs(targetScale - baseS) <= 0.05f
                LongImageMode.WIDE_PANO -> targetScale <= 1.02f
            }
            onPagerScrollAllowedChanged(canPage)
            onZoomedStateChanged(targetScale > baseS + 0.08f || activeCorner != CornerFocus.NONE)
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
            val next = (targetScale + externalScaleDelta * 0.0045f).coerceIn(1f, 4.5f)
            targetScale = next
            targetOffset = if (next <= 1.001f) Offset.Zero else clampOffset(targetOffset, next, boxSize, imageSize)
            onConsumeScaleDelta()
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .onSizeChanged { boxSize = it }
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
                    val inCornerQuadrant = inOuterRing && dxRatio > 0.46f && dyRatio > 0.46f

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
            .pointerInput(longMode, imageSize) {
                val slop = viewConfiguration.touchSlop
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    var totalDx = 0f
                    var totalDy = 0f
                    var isDragging = false

                    while (true) {
                        val event = awaitPointerEvent()
                        val pressed = event.changes.count { it.pressed }
                        if (pressed == 0) break

                        if (pressed >= 2) {
                            isDragging = true
                            animateSnap = false
                            activeCorner = CornerFocus.NONE
                            val next = (targetScale * event.calculateZoom()).coerceIn(1f, 4.5f)
                            targetScale = next
                            targetOffset = clampOffset(targetOffset + event.calculatePan(), next, boxSize, imageSize)
                            event.changes.forEach { change -> change.consume() }
                        } else if (targetScale > 1.001f) {
                            val change = event.changes.first()
                            val delta = change.positionChange()
                            totalDx += delta.x
                            totalDy += delta.y

                            if (!isDragging && hypot(totalDx, totalDy) > slop) {
                                isDragging = true
                            }

                            if (isDragging) {
                                val (baseS, _) = computeInitialFit()
                                val isTallDefaultFit = longMode == LongImageMode.TALL_STRIP && abs(targetScale - baseS) <= 0.05f

                                if (isTallDefaultFit) {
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
            }
            .pointerInput(longMode, imageSize) {
                detectTapGestures(
                    onTap = { onSingleTap() },
                    onDoubleTap = {
                        animateSnap = true
                        activeCorner = CornerFocus.NONE
                        val (baseS, baseOff) = computeInitialFit()
                        if (targetScale > baseS + 0.2f) {
                            targetScale = baseS
                            targetOffset = baseOff
                        } else {
                            val nextScale = maxOf(2.2f, baseS * 1.75f).coerceAtMost(4.5f)
                            targetScale = nextScale
                            targetOffset = Offset.Zero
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

@Composable
private fun UgoiraPlayerPage(
    illust: Illust,
    fallbackModel: Any?,
    onSingleTap: () -> Unit,
) {
    val context = LocalContext.current
    var frames by remember(illust.id) { mutableStateOf<List<Pair<android.graphics.Bitmap, Long>>>(emptyList()) }
    var frameIndex by remember(illust.id) { mutableIntStateOf(0) }
    var playing by remember(illust.id) { mutableStateOf(true) }
    var loadingZip by remember(illust.id) { mutableStateOf(true) }

    LaunchedEffect(illust.id) {
        loadingZip = true
        val decoded = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            runCatching {
                val meta = ceui.pixiv.api.Client.appApi.getGifPackage(illust.id).ugoira_metadata
                    ?: return@runCatching emptyList()
                val zipUrl = meta.zip_urls?.medium ?: return@runCatching emptyList()
                val frameSpecs = meta.frames.orEmpty()

                val parsedSpecs: List<Pair<String, Long>> = frameSpecs.mapNotNull { spec ->
                    if (spec == null) return@mapNotNull null
                    val cls = spec.javaClass
                    val fileName = runCatching {
                        cls.getMethod("getFile").invoke(spec) as? String
                    }.getOrNull() ?: runCatching {
                        cls.getField("file").get(spec) as? String
                    }.getOrNull() ?: runCatching {
                        cls.getDeclaredField("file").apply { isAccessible = true }.get(spec) as? String
                    }.getOrNull()

                    val delayMs: Long = runCatching {
                        (cls.getMethod("getDelay").invoke(spec) as? Number)?.toLong()
                    }.getOrNull() ?: runCatching {
                        (cls.getField("delay").get(spec) as? Number)?.toLong()
                    }.getOrNull() ?: runCatching {
                        ((cls.getDeclaredField("delay").apply { isAccessible = true }.get(spec) as? Number)?.toLong()
                    }.getOrNull() ?: 60L

                    if (!fileName.isNullOrBlank()) {
                        java.io.File(fileName).name to delayMs.coerceAtLeast(16L)
                    } else {
                        null
                    }
                }

                val rootDir = java.io.File(context.cacheDir, "wear_ugoira/${illust.id}")
                if (!rootDir.exists()) rootDir.mkdirs()

                val needExtract = if (parsedSpecs.isNotEmpty()) {
                    parsedSpecs.any { !java.io.File(rootDir, it.first).exists() }
                } else {
                    rootDir.listFiles().isNullOrEmpty()
                }

                if (needExtract) {
                    val clientBuilder = okhttp3.OkHttpClient.Builder()
                        .protocols(java.util.Collections.singletonList(okhttp3.Protocol.HTTP_1_1))
                    runCatching { Class.forName("ceui.pixiv.wearos.WatchLocalProxy").getMethod("proxyOrNull").invoke(null) as? java.net.Proxy }.getOrNull()?.let { clientBuilder.proxy(it) }
                    val req = okhttp3.Request.Builder()
                        .url(zipUrl)
                        .addHeader("Referer", "https://www.pixiv.net/")
                        .build()
                    clientBuilder.build().newCall(req).execute().use { resp ->
                        if (!resp.isSuccessful) return@runCatching emptyList()
                        val bodyStream = resp.body?.byteStream() ?: return@runCatching emptyList()
                        java.util.zip.ZipInputStream(java.io.BufferedInputStream(bodyStream)).use { zis ->
                            var entry = zis.nextEntry
                            while (entry != null) {
                                if (!entry.isDirectory) {
                                    val outFile = java.io.File(rootDir, java.io.File(entry.name).name)
                                    java.io.FileOutputStream(outFile).use { fos ->
                                        zis.copyTo(fos)
                                    }
                                }
                                zis.closeEntry()
                                entry = zis.nextEntry
                            }
                        }
                    }
                }

                val opts = android.graphics.BitmapFactory.Options().apply { inSampleSize = 1 }
                val orderedFrames: List<Pair<java.io.File, Long>> = if (parsedSpecs.isNotEmpty()) {
                    parsedSpecs.map { (name, d) -> java.io.File(rootDir, name) to d }
                } else {
                    rootDir.listFiles()
                        ?.filter { it.isFile }
                        ?.sortedBy { it.name }
                        ?.map { it to 60L }
                        .orEmpty()
                }

                orderedFrames.mapNotNull { (f, d) ->
                    if (!f.exists()) return@mapNotNull null
                    val bmp = android.graphics.BitmapFactory.decodeFile(f.absolutePath, opts) ?: return@mapNotNull null
                    bmp to d
                }
            }.getOrDefault(emptyList())
        }
        frames = decoded
        loadingZip = false
    }

    LaunchedEffect(frames, playing) {
        if (frames.size > 1 && playing) {
            while (true) {
                val idx = frameIndex % frames.size
                delay(frames[idx].second)
                frameIndex = (idx + 1) % frames.size
            }
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
            ) {
                if (frames.size > 1) {
                    playing = !playing
                }
                onSingleTap()
            },
        contentAlignment = Alignment.Center,
    ) {
        if (frames.isNotEmpty()) {
            val currentBmp = frames[frameIndex % frames.size].first
            androidx.compose.foundation.Image(
                bitmap = currentBmp.asImageBitmap(),
                contentDescription = null,
                contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxSize(),
            )
            if (!playing) {
                Text(
                    text = "动图已暂停 · 点击继续",
                    style = MaterialTheme.typography.labelSmall,
                    color = Color.White,
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .padding(top = 14.dp)
                        .background(Color.Black.copy(alpha = 0.65f), CircleShape)
                        .padding(horizontal = 10.dp, vertical = 3.dp),
                )
            }
        } else {
            WatchImage(
                model = fallbackModel,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Fit,
                targetSize = 1024,
            )
            if (loadingZip) {
                Text(
                    text = "正在加载动图帧序列…",
                    style = MaterialTheme.typography.labelSmall,
                    color = Color.White,
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .padding(top = 14.dp)
                        .background(Color.Black.copy(alpha = 0.65f), CircleShape)
                        .padding(horizontal = 10.dp, vertical = 3.dp),
                )
            }
        }
    }
}
