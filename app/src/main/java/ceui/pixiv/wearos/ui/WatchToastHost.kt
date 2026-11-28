package ceui.pixiv.wearos.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.wear.compose.material3.Card
import androidx.wear.compose.material3.CardDefaults
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.Text
import kotlinx.coroutines.delay

/**
 * 全局提示状态。任何一层（Java / Kotlin / 协程回调）都能往里塞一条文案，
 * 由 Compose 顶层把它画成 M3 微胶囊浮层 —— 不再往 `android.R.id.content` 上强塞 View。
 */
class WatchToastState {
    var message by mutableStateOf<String?>(null)
        internal set
    var token by mutableIntStateOf(0)
        internal set

    fun show(text: CharSequence?) {
        val value = text?.toString()?.trim().orEmpty()
        if (value.isEmpty()) {
            return
        }
        message = value
        token++
    }

    fun clear() {
        message = null
    }
}

/** 全局单例总线（Java 侧也调得到，方法都是 @JvmStatic）。 */
object WatchToastBus {

    val state = WatchToastState()

    @JvmStatic
    fun show(text: CharSequence?) {
        state.show(text)
    }

    @JvmStatic
    fun clear() {
        state.clear()
    }
}

/** 挂在页面最上层的浮层：底部圆弧内侧的胶囊，1.8s 后自动消失。 */
@Composable
fun WatchToastHost(state: WatchToastState) {
    val message = state.message
    val shown = message != null
    val alpha by animateFloatAsState(targetValue = if (shown) 1f else 0f, label = "watch-toast")

    LaunchedEffect(state.token) {
        if (state.message != null) {
            delay(1800)
            state.message = null
        }
    }

    if (message != null) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(bottom = 64.dp),
            contentAlignment = Alignment.BottomCenter,
        ) {
            Card(
                modifier = Modifier
                    .widthIn(max = 240.dp)
                    .alpha(alpha),
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                ),
            ) {
                Text(
                    text = message,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 4.dp),
                )
            }
        }
    }
}
