package ceui.pixiv.wearos.ui

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.wear.compose.foundation.lazy.TransformingLazyColumn
import androidx.wear.compose.foundation.lazy.items
import androidx.wear.compose.foundation.lazy.rememberTransformingLazyColumnState
import androidx.wear.compose.material3.AppScaffold
import androidx.wear.compose.material3.ButtonDefaults
import androidx.wear.compose.material3.CompactButton
import androidx.wear.compose.material3.Icon
import androidx.wear.compose.material3.ListHeader
import androidx.wear.compose.material3.ScreenScaffold
import androidx.wear.compose.material3.Text

/**
 * 来源选择页 —— 一屏四个官方 [CompactButton]，当前来源用 tonal 底色标出来。
 *
 * <p>没有做成首页顶栏的一排按钮：圆表横向只有 ~330dp，五个带字的按钮挤在一起必然越界，
 * 这也是上一版环形菜单看起来像一坨的直接原因。列表式的选择器在圆表上永远不越界。
 */
@Composable
fun SourceScreen(
    current: FeedSource,
    onPick: (FeedSource) -> Unit,
    onBack: () -> Unit,
) {
    val listState = rememberTransformingLazyColumnState()

    AppScaffold {
        ScreenScaffold(scrollState = listState, edgeButton = {}) { contentPadding ->
            TransformingLazyColumn(
                state = listState,
                contentPadding = contentPadding,
            ) {
                item { ListHeader { Text("作品来源") } }

                items(FeedSource.entries) { source ->
                    CompactButton(
                        onClick = { onPick(source) },
                        modifier = Modifier.fillMaxWidth(),
                        icon = { Icon(source.icon, contentDescription = null) },
                        colors = if (source == current) {
                            ButtonDefaults.filledTonalButtonColors()
                        } else {
                            ButtonDefaults.buttonColors()
                        },
                        label = { Text(source.label) },
                    )
                }

                item {
                    CompactButton(
                        onClick = onBack,
                        modifier = Modifier.fillMaxWidth(),
                        icon = { Icon(Icons.Filled.Close, contentDescription = null) },
                        label = { Text("返回") },
                    )
                }
            }
        }
    }
}
