package ceui.pixiv.wearos.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.wear.compose.material3.ColorScheme
import androidx.wear.compose.material3.MaterialTheme

/**
 * Pixiv 风格 Wear OS 主题：纯黑（AMOLED 省电）背景 + 晴空蓝主色 + 分层的 surface 容器。
 *
 * <p>所有色值都塞进官方 [ColorScheme] 的槽位里，组件仍然从 `MaterialTheme.colorScheme` 取色 ——
 * 不是自绘、不是硬编码组件背景。
 */
private val PixivWatchColorScheme = ColorScheme(
    primary = Color(0xFF4DB6FF),
    onPrimary = Color(0xFF003258),
    primaryContainer = Color(0xFF00497D),
    onPrimaryContainer = Color(0xFFD1E4FF),
    secondary = Color(0xFF8CD0FF),
    onSecondary = Color(0xFF00344F),
    secondaryContainer = Color(0xFF1E3344),
    onSecondaryContainer = Color(0xFFCDE5FF),
    background = Color.Black,
    onBackground = Color(0xFFE6EBF0),
    surfaceContainerLow = Color(0xFF101418),
    surfaceContainer = Color(0xFF171D23),
    surfaceContainerHigh = Color(0xFF202830),
    onSurface = Color(0xFFE8EEF5),
    onSurfaceVariant = Color(0xFF9FB0C2),
    outline = Color(0xFF425160),
    outlineVariant = Color(0xFF28333E),
)

@Composable
fun WatchAppTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = PixivWatchColorScheme,
        content = content,
    )
}
