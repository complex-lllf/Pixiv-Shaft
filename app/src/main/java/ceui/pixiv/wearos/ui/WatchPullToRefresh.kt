package ceui.pixiv.wearos.ui

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerId
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.wear.compose.foundation.lazy.ScalingLazyListState

/**
 * 手表列表的「到顶下拉刷新」手势。
 *
 * <p>为什么不用 `NestedScrollConnection`：`ScalingLazyColumn` 内部自带一个 overscroll 节点
 * （默认 `rememberOverscrollEffect()`），列表到顶后继续下拉时位移先在**内层**被它吃掉做拉伸动画，
 * 外层的 `onPreScroll` 拿到的 `available.y` 是 0 —— 所以"在顶部 + 往下拉"永远不成立，
 * 这也是前几版怎么改判断条件都没反应的真正原因。
 *
 * <p>这里改在 [PointerEventPass.Initial] 阶段**旁路观察**原始触点：Initial 是事件自顶向下分发的
 * 第一站，早于列表的拖拽识别、早于 overscroll、早于卡片点击；我们全程不调用 `consume()`，
 * 因此不会影响正常滚动、点击和顶栏显隐。
 *
 * <p>只在 `!listState.canScrollBackward`（到顶）时累加向下的位移，手指回推或列表未到顶就清零；
 * 松手时若已超过阈值就触发刷新，并做一次震动反馈。
 */
@Composable
fun rememberPullToRefreshModifier(
    listState: ScalingLazyListState,
    isRefreshing: Boolean,
    onRefresh: () -> Unit,
    onProgress: (Float) -> Unit,
    threshold: Dp = 44.dp,
): Modifier {
    val density = LocalDensity.current
    val haptic = LocalHapticFeedback.current
    val thresholdPx = remember(density, threshold) { with(density) { threshold.toPx() } }

    val refreshing by rememberUpdatedState(isRefreshing)
    val refreshCallback by rememberUpdatedState(onRefresh)
    val progressCallback by rememberUpdatedState(onProgress)

    return remember(listState, thresholdPx) {
        Modifier.pointerInput(listState, thresholdPx) {
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                android.util.Log.i("WatchPull2", "DOWN at ${down.position}")
                var pointerId: PointerId = down.id
                var lastY = down.position.y
                var accum = 0f
                var hapticFired = false
                try {
                    while (true) {
                        val event = awaitPointerEvent(pass = PointerEventPass.Initial)
                        val pressed = event.changes.filter { it.pressed }
                        if (pressed.isEmpty()) {
                            android.util.Log.i("WatchPull2", "UP accum=$accum threshold=$thresholdPx")
                            if (accum >= thresholdPx && !refreshing) {
                                android.util.Log.i("WatchPull2", "TRIGGER refresh")
                                refreshCallback()
                            }
                            break
                        }
                        // 多指：锁定第一根手指；它抬起就平滑交给下一根，避免坐标跳变。
                        val change = pressed.firstOrNull { it.id == pointerId } ?: pressed.first().also {
                            pointerId = it.id
                            lastY = it.position.y
                        }
                        val dy = change.position.y - lastY
                        lastY = change.position.y

                        if (refreshing) {
                            accum = 0f
                            progressCallback(0f)
                            continue
                        }

                        android.util.Log.i(
                            "WatchPull2",
                            "move dy=$dy accum=$accum canBack=${listState.canScrollBackward} refreshing=$refreshing",
                        )
                        if (!listState.canScrollBackward && dy > 0f) {
                            // 到顶还继续往下拉：加一点阻尼，手感不至于一拉就满
                            accum = (accum + dy * 0.65f).coerceIn(0f, thresholdPx * 1.25f)
                            val progress = (accum / thresholdPx).coerceIn(0f, 1f)
                            progressCallback(progress)
                            if (progress >= 1f && !hapticFired) {
                                android.util.Log.i("WatchPull2", "READY (haptic)")
                                hapticFired = true
                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            } else if (progress < 0.85f) {
                                hapticFired = false
                            }
                        } else if (accum > 0f) {
                            // 手指回推，或列表还没到顶：进度退回去
                            accum = (accum + dy).coerceAtLeast(0f)
                            progressCallback((accum / thresholdPx).coerceIn(0f, 1f))
                        }
                    }
                } finally {
                    progressCallback(0f)
                }
            }
        }
    }
}
