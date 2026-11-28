package ceui.pixiv.wearos.ui

import androidx.compose.runtime.Composable
import androidx.wear.compose.material3.MaterialTheme

/**
 * 手表端唯一的主题入口。
 *
 * <p>直接用官方 [MaterialTheme] 的默认深色配色（Wear M3 的 baseline ColorScheme 本身就是黑底），
 * 不自己拼颜色、不覆盖任何 token —— 圆表上「黑底 + 官方容器色」就是 M3 手表该有的样子。
 */
@Composable
fun WatchAppTheme(content: @Composable () -> Unit) {
    MaterialTheme(content = content)
}
