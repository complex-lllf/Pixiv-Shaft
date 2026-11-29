package ceui.pixiv.wearos.ui

import android.content.Context
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Speed
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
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
import ceui.pixiv.session.SessionManager
import ceui.pixiv.wearos.MihomoNodes
import ceui.pixiv.wearos.WatchMihomo
import ceui.pixiv.wearos.WatchPrefs
import com.bumptech.glide.Glide
import java.io.File
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 精简设置页：画质、R-18 过滤、图片缓存、Refresh Token。
 *
 * <p>只放手表上真会用的四项，不搬手机端那套几十页的设置。
 */
@Composable
fun SettingsScreen(
    onReLogin: () -> Unit,
    onBack: () -> Unit,
) {
    val listState = rememberScalingLazyListState()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var cacheMb by remember { mutableStateOf<Float?>(null) }
    var clearing by remember { mutableStateOf(false) }
    var proxyEnabled by remember { mutableStateOf(WatchPrefs.localProxyEnabled) }
    var mihomoRunning by remember { mutableStateOf(WatchMihomo.isRunning()) }
    var hasConfig by remember { mutableStateOf(WatchMihomo.hasConfig(context)) }
    var showNodes by remember { mutableStateOf(false) }

    // 内核在跑就把节点列表拉一次（并恢复上次手动选的节点）。
    LaunchedEffect(mihomoRunning) {
        if (mihomoRunning) {
            MihomoNodes.sync(restoreSaved = true)
        }
    }

    // 只走系统文件选择器，不给粘贴框：手表上贴一大段 YAML 不现实。
    val yamlPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) {
            scope.launch {
                WatchMihomo.importConfig(context, uri)
                    .onSuccess { port ->
                        hasConfig = true
                        MihomoNodes.reset()
                        showNodes = false
                        WatchToastBus.show("YAML 已导入，端口 $port")
                    }
                    .onFailure { error ->
                        WatchToastBus.show("导入失败：" + (error.message ?: "未知错误"))
                    }
            }
        }
    }

    suspend fun refreshCacheSize() {
        cacheMb = withContext(Dispatchers.IO) { dirSizeMb(context.cacheDir) }
    }

    LaunchedEffect(Unit) { refreshCacheSize() }

    AppScaffold {
        ScreenScaffold(
            scrollState = listState,
            edgeButton = {
                EdgeButton(onClick = onBack) {
                    Text("返回")
                }
            },
        ) { padding ->
            ScalingLazyColumn(state = listState, autoCentering = null, contentPadding = watchContentPadding(padding)) {
                item { BackRow(onBack) }
                item {
                    CompactButton(
                        onClick = {
                            val next = !WatchUiFlags.useLargeThumb
                            WatchUiFlags.useLargeThumb = next
                            WatchPrefs.useLargeThumbnail = next
                        },
                        modifier = Modifier.fillMaxWidth(),
                        label = {
                            Text("列表画质：" + if (WatchUiFlags.useLargeThumb) "大图" else "中图")
                        },
                    )
                }
                item {
                    CompactButton(
                        onClick = {
                            val next = !WatchUiFlags.hideR18
                            WatchUiFlags.hideR18 = next
                            WatchPrefs.hideR18 = next
                        },
                        modifier = Modifier.fillMaxWidth(),
                        label = {
                            Text("隐藏 R-18：" + if (WatchUiFlags.hideR18) "开" else "关")
                        },
                    )
                }
                item {
                    CompactButton(
                        onClick = {
                            yamlPicker.launch(arrayOf("*/*"))
                        },
                        modifier = Modifier.fillMaxWidth(),
                        label = {
                            Text(if (hasConfig) "重新选择 YAML" else "选择 YAML 配置")
                        },
                    )
                }
                item {
                    CompactButton(
                        onClick = {
                            if (mihomoRunning) {
                                WatchMihomo.stop()
                                MihomoNodes.reset()
                                showNodes = false
                                mihomoRunning = false
                                proxyEnabled = false
                                WatchPrefs.localProxyEnabled = false
                                WatchToastBus.show("内核已停止")
                            } else {
                                scope.launch {
                                    WatchMihomo.start(context)
                                        .onSuccess { port ->
                                            mihomoRunning = true
                                            proxyEnabled = true
                                            WatchPrefs.localProxyAddress = "127.0.0.1:$port"
                                            WatchPrefs.localProxyEnabled = true
                                            MihomoNodes.sync(restoreSaved = true)
                                            WatchToastBus.show("内核已启动：$port，重启中…")
                                            ceui.lisa.utils.Common.restart()
                                        }
                                        .onFailure { error ->
                                            WatchToastBus.show(
                                                "启动失败：" + (error.message ?: "未知错误"),
                                            )
                                        }
                                }
                            }
                        },
                        modifier = Modifier.fillMaxWidth(),
                        colors = if (mihomoRunning) {
                            ButtonDefaults.buttonColors()
                        } else {
                            ButtonDefaults.filledTonalButtonColors()
                        },
                        label = {
                            Text(
                                "内置代理：" + when {
                                    mihomoRunning -> "运行中"
                                    hasConfig -> "已配置，未启动"
                                    else -> "未配置"
                                },
                            )
                        },
                    )
                }
                if (mihomoRunning) {
                    item {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            CompactButton(
                                onClick = {
                                    showNodes = !showNodes
                                    if (showNodes && MihomoNodes.availableNodes.isEmpty()) {
                                        scope.launch { MihomoNodes.sync(restoreSaved = true) }
                                    }
                                },
                                modifier = Modifier.weight(1f),
                                colors = selectedButtonColors(showNodes),
                                label = {
                                    Text(
                                        text = "节点：" + MihomoNodes.selectedProxy.ifEmpty { "选择" },
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                },
                            )
                            if (showNodes) {
                                CompactButton(
                                    onClick = { scope.launch { MihomoNodes.testAllDelays() } },
                                    icon = { Icon(Icons.Filled.Speed, contentDescription = null) },
                                    label = { Text(if (MihomoNodes.testingDelays) "测速中" else "测速") },
                                )
                            }
                        }
                    }
                    if (showNodes) {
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
                                            modifier = Modifier.fillMaxWidth(0.72f),
                                        )
                                        if (delayMs != null) {
                                            Text(
                                                text = if (delayMs > 0) "${delayMs}ms" else "超时",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            )
                                        }
                                    }
                                },
                            )
                        }
                    }
                }
                item {
                    CompactButton(
                        onClick = {
                            if (!clearing) {
                                clearing = true
                                runCatching { Glide.get(context).clearMemory() }
                                scope.launch {
                                    withContext(Dispatchers.IO) {
                                        runCatching { Glide.get(context).clearDiskCache() }
                                    }
                                    cacheMb = withContext(Dispatchers.IO) {
                                        dirSizeMb(context.cacheDir)
                                    }
                                    clearing = false
                                    WatchToastBus.show("图片缓存已清理")
                                }
                            }
                        },
                        modifier = Modifier.fillMaxWidth(),
                        label = {
                            Text(
                                text = if (clearing) {
                                    "清理中…"
                                } else {
                                    "清理图片缓存 " + (cacheMb?.let {
                                        String.format(Locale.US, "%.1f MB", it)
                                    } ?: "")
                                },
                            )
                        },
                    )
                }
                item {
                    Text(
                        text = "Refresh Token",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(start = 24.dp, top = 6.dp),
                    )
                }
                item {
                    Text(
                        text = maskedRefreshToken(),
                        style = MaterialTheme.typography.bodyExtraSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 24.dp),
                    )
                }
                item {
                    CompactButton(
                        onClick = onReLogin,
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text("重新登录") },
                    )
                }
            }
        }
    }
}

private fun maskedRefreshToken(): String {
    val token = SessionManager.refreshToken ?: return "当前没有登录"
    if (token.length <= 12) {
        return token
    }
    return token.take(6) + "…" + token.takeLast(4)
}

private fun dirSizeMb(dir: File): Float {
    if (!dir.exists()) {
        return 0f
    }
    var total = 0L
    runCatching {
        dir.walkTopDown().forEach { file ->
            if (file.isFile) {
                total += file.length()
            }
        }
    }
    return total / (1024f * 1024f)
}
