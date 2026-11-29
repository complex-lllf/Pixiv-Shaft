package ceui.pixiv.wearos.ui

import android.content.Context
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext

/**
 * 下拉刷新到阈值时的震动反馈。
 *
 * <p>没用 `LocalHapticFeedback.performHapticFeedback`：Wear 上它走的是 View 的
 * `HapticFeedbackConstants`，很多机型（包括 Galaxy Watch 7）对 `LONG_PRESS` 基本没有手感，
 * 实测用户完全感知不到。这里直接用 [Vibrator] 来一次 28ms 的短震，能明确感知。
 */
@Composable
fun rememberRefreshHaptic(): () -> Unit {
    val context = LocalContext.current
    return remember(context) {
        {
            runCatching {
                val vibrator: Vibrator? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    (context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager)
                        ?.defaultVibrator
                } else {
                    @Suppress("DEPRECATION")
                    context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
                }
                if (vibrator != null && vibrator.hasVibrator()) {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                        vibrator.vibrate(VibrationEffect.createOneShot(28L, 180))
                    } else {
                        @Suppress("DEPRECATION")
                        vibrator.vibrate(28L)
                    }
                }
            }
        }
    }
}
