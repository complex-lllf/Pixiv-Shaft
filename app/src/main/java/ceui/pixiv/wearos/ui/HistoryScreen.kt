package ceui.pixiv.wearos.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.wear.compose.foundation.lazy.ScalingLazyColumn
import androidx.wear.compose.foundation.lazy.items
import androidx.wear.compose.foundation.lazy.rememberScalingLazyListState
import androidx.wear.compose.material3.AppScaffold
import androidx.wear.compose.material3.ButtonDefaults
import androidx.wear.compose.material3.CompactButton
import androidx.wear.compose.material3.EdgeButton
import androidx.wear.compose.material3.Icon
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.ScreenScaffold
import androidx.wear.compose.material3.Text
import ceui.pixiv.api.model.Illust
import ceui.pixiv.wearos.WatchPrefs
import kotlinx.coroutines.delay

@Composable
fun HistoryScreen(
    onOpenDetail: (Illust) -> Unit,
    onBack: () -> Unit,
) {
    val listState = rememberScalingLazyListState(initialCenterItemIndex = 0)
    var records by remember { mutableStateOf(WatchPrefs.browseHistory()) }
    var confirmClear by remember { mutableStateOf(false) }

    LaunchedEffect(confirmClear) {
        if (confirmClear) {
            delay(3000)
            confirmClear = false
        }
    }

    AppScaffold {
        ScreenScaffold(
            scrollState = listState,
            edgeButton = {
                EdgeButton(onClick = onBack) {
                    Text("返回")
                }
            },
        ) { padding ->
            ScalingLazyColumn(
                state = listState,
                autoCentering = null,
                contentPadding = watchContentPadding(padding),
            ) {
                item { BackRow(onBack) }
                item {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 4.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "浏览历史 (${records.size})",
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        if (records.isNotEmpty()) {
                            CompactButton(
                                onClick = {
                                    if (!confirmClear) {
                                        confirmClear = true
                                    } else {
                                        confirmClear = false
                                        WatchPrefs.clearBrowseHistory()
                                        records = emptyList()
                                        WatchToastBus.show("已清空浏览历史")
                                    }
                                },
                                colors = if (confirmClear) {
                                    ButtonDefaults.filledTonalButtonColors(
                                        containerColor = MaterialTheme.colorScheme.errorContainer,
                                    )
                                } else {
                                    ButtonDefaults.filledTonalButtonColors()
                                },
                                icon = {
                                    Icon(
                                        imageVector = Icons.Filled.Delete,
                                        contentDescription = null,
                                        tint = if (confirmClear) MaterialTheme.colorScheme.onErrorContainer else Color.Unspecified,
                                    )
                                },
                                label = {
                                    Text(
                                        text = if (confirmClear) "确认清空" else "清空",
                                        color = if (confirmClear) MaterialTheme.colorScheme.onErrorContainer else Color.Unspecified,
                                    )
                                },
                            )
                        }
                    }
                }
                if (records.isEmpty()) {
                    item { EmptyHint("暂无浏览记录") }
                } else {
                    items(records, key = { it.id }) { illust ->
                        IllustCard(illust = illust, onClick = { onOpenDetail(illust) })
                    }
                }
            }
        }
    }
}
