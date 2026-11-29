package ceui.pixiv.wearos.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Speed
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.wear.compose.foundation.lazy.ScalingLazyColumn
import androidx.wear.compose.foundation.lazy.items
import androidx.wear.compose.foundation.lazy.rememberScalingLazyListState
import androidx.wear.compose.material3.AppScaffold
import androidx.wear.compose.material3.CompactButton
import androidx.wear.compose.material3.EdgeButton
import androidx.wear.compose.material3.Icon
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.ScreenScaffold
import androidx.wear.compose.material3.ScrollIndicator
import androidx.wear.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import ceui.pixiv.wearos.MihomoNodes
import ceui.pixiv.wearos.WatchMihomo
import kotlinx.coroutines.launch

/**
 * 节点选择页：从内置内核的控制口（`/proxies`）拉策略组里的节点，点一下切过去，可并发测延迟。
 *
 * <p>独立成页而不是塞在设置页里：机场动辄几十个节点，跟着设置项滚会让「清缓存 / 重新登录」
 * 这些常用项被顶到几十屏之外。
 */
@Composable
fun MihomoNodesScreen(onBack: () -> Unit) {
    val listState = rememberScalingLazyListState(initialCenterItemIndex = 0)
    val scope = rememberCoroutineScope()
    var running by remember { mutableStateOf(WatchMihomo.isRunning()) }
    var syncing by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        WatchMihomo.refreshRunningState()
        running = WatchMihomo.isRunning()
        if (running) {
            syncing = true
            MihomoNodes.sync(restoreSaved = true)
            syncing = false
        }
    }

    AppScaffold {
        ScreenScaffold(
            scrollState = listState,
            scrollIndicator = { ScrollIndicator(state = listState) },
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
                    Text(
                        text = if (MihomoNodes.activeGroup.isEmpty()) {
                            "策略组"
                        } else {
                            "策略组 " + MihomoNodes.activeGroup
                        } + " · " + MihomoNodes.availableNodes.size + " 个节点",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 24.dp),
                    )
                }

                if (MihomoNodes.groups.size > 1) {
                    item {
                        // 策略组切换：订阅里通常有 Proxy(select) 和 Auto(url-test) 之类几个组，
                        // 这里选「要编辑哪个组」，规则实际命中哪个组由 YAML 的 rules 决定。
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            MihomoNodes.groups.forEach { group ->
                                CompactButton(
                                    onClick = {
                                        scope.launch {
                                            syncing = true
                                            val ok = MihomoNodes.switchGroup(group)
                                            syncing = false
                                            if (!ok) {
                                                WatchToastBus.show("切换策略组失败")
                                            }
                                        }
                                    },
                                    colors = selectedButtonColors(group == MihomoNodes.activeGroup),
                                    label = { Text(group, maxLines = 1) },
                                )
                            }
                        }
                    }
                }

                item {
                    Text(
                        text = "当前：" + MihomoNodes.selectedProxy.ifEmpty { "未知" },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(horizontal = 24.dp, vertical = 2.dp),
                    )
                }

                if (!running) {
                    item {
                        Text(
                            text = "内核没在跑。先回设置页启动「内置代理」，再回来选节点。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 24.dp, vertical = 6.dp),
                        )
                    }
                    item {
                        CompactButton(
                            onClick = {
                                running = WatchMihomo.isRunning()
                                if (running) {
                                    scope.launch {
                                        syncing = true
                                        MihomoNodes.sync(restoreSaved = true)
                                        syncing = false
                                    }
                                } else {
                                    WatchToastBus.show("内核仍未启动")
                                }
                            },
                            modifier = Modifier.fillMaxWidth(),
                            label = { Text("重新检测内核") },
                        )
                    }
                } else {
                    item {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            CompactButton(
                                onClick = {
                                    if (!syncing) {
                                        scope.launch {
                                            syncing = true
                                            val ok = MihomoNodes.sync(restoreSaved = true)
                                            syncing = false
                                            WatchToastBus.show(if (ok) "已刷新节点列表" else "拉取失败")
                                        }
                                    }
                                },
                                label = { Text(if (syncing) "刷新中" else "刷新") },
                            )
                            CompactButton(
                                onClick = { scope.launch { MihomoNodes.testAllDelays() } },
                                icon = { Icon(Icons.Filled.Speed, contentDescription = null) },
                                label = { Text(if (MihomoNodes.testingDelays) "测速中" else "测速") },
                            )
                        }
                    }

                    if (MihomoNodes.availableNodes.isEmpty()) {
                        item {
                            Text(
                                text = if (syncing) "正在读取节点…" else "没有读到节点，点「刷新」重试",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 24.dp, vertical = 6.dp),
                            )
                        }
                    }

                    items(MihomoNodes.availableNodes, key = { it }) { node ->
                        val isSelected = node == MihomoNodes.selectedProxy
                        val delayMs = MihomoNodes.nodeDelays[node]
                        CompactButton(
                            onClick = {
                                scope.launch {
                                    val ok = MihomoNodes.select(node)
                                    WatchToastBus.show(if (ok) "已切至 " + node else "切换失败")
                                }
                            },
                            modifier = Modifier.fillMaxWidth(),
                            colors = selectedButtonColors(isSelected),
                            label = {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        text = node,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.fillMaxWidth(0.7f),
                                    )
                                    if (delayMs != null) {
                                        Text(
                                            text = if (delayMs > 0) delayMs.toString() + "ms" else "超时",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = if (delayMs > 0) {
                                                MaterialTheme.colorScheme.onSurfaceVariant
                                            } else {
                                                MaterialTheme.colorScheme.error
                                            },
                                        )
                                    }
                                }
                            },
                        )
                    }
                }
            }
        }
    }
}
