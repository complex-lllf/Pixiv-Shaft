package ceui.pixiv.wearos.ui

import android.content.Context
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
import ceui.pixiv.wearos.WatchLocalProxy
import ceui.pixiv.wearos.WatchMihomo
import ceui.pixiv.wearos.WatchPrefs
import com.bumptech.glide.Glide
import java.io.File
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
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
    onOpenNodes: () -> Unit,
    onOpenFilePicker: () -> Unit,
    onOpenProfileManager: () -> Unit = {},
    onOpenAccountSwitcher: () -> Unit = {},
    onBack: () -> Unit,
) {
    val listState = rememberScalingLazyListState(initialCenterItemIndex = 0)
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var cacheMb by remember { mutableStateOf<Float?>(null) }
    var clearing by remember { mutableStateOf(false) }
    var proxyEnabled by remember { mutableStateOf(WatchPrefs.localProxyEnabled) }
    // 启动内核后 App 重启过一次，进程句柄丢了，得主动探一次控制口才知道内核还在不在。
    var mihomoRunning by remember { mutableStateOf(WatchMihomo.isRunning()) }
    var hasConfig by remember { mutableStateOf(WatchMihomo.hasConfig(context)) }
    var configName by remember { mutableStateOf(WatchPrefs.mihomoConfigSource) }
    var subUrlInput by remember { mutableStateOf(WatchPrefs.mihomoSubUrl) }
    var showSubInput by remember { mutableStateOf(false) }
    var fetchingSub by remember { mutableStateOf(false) }
    var crownZoom by remember { mutableStateOf(WatchPrefs.viewerCrownZoom) }
    var confirmLogout by remember { mutableStateOf(false) }
    var confirmClearCache by remember { mutableStateOf(false) }
    var mutedTags by remember { mutableStateOf(WatchPrefs.mutedTags()) }
    var newMutedTag by remember { mutableStateOf("") }
    var showMuteInput by remember { mutableStateOf(false) }

    // 内核在跑就把节点列表拉一次（并恢复上次手动选的节点），设置页才好显示当前节点名。
    LaunchedEffect(Unit) {
        WatchMihomo.refreshRunningState()
        mihomoRunning = WatchMihomo.isRunning()
    }

    LaunchedEffect(mihomoRunning, configName) {
        hasConfig = WatchMihomo.hasConfig(context)
        if (mihomoRunning) {
            MihomoNodes.sync(restoreSaved = true)
        }
    }

    suspend fun refreshCacheSize() {
        cacheMb = withContext(Dispatchers.IO) { dirSizeMb(context.cacheDir) }
    }

    LaunchedEffect(Unit) { refreshCacheSize() }

    LaunchedEffect(confirmLogout) {
        if (confirmLogout) {
            delay(3000)
            confirmLogout = false
        }
    }

    LaunchedEffect(confirmClearCache) {
        if (confirmClearCache) {
            delay(3000)
            confirmClearCache = false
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
                            val next = !crownZoom
                            crownZoom = next
                            WatchPrefs.viewerCrownZoom = next
                        },
                        modifier = Modifier.fillMaxWidth(),
                        label = {
                            Text("看图器表冠：" + if (crownZoom) "缩放" else "翻页")
                        },
                    )
                }
                item {
                    CompactButton(
                        onClick = onOpenProfileManager,
                        modifier = Modifier.fillMaxWidth(),
                        label = {
                            Text(
                                text = "配置管理",
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        },
                    )
                }
                item {
                    CompactButton(
                        onClick = {
                            if (mihomoRunning) {
                                WatchMihomo.stop()
                                MihomoNodes.reset()
                                mihomoRunning = false
                                proxyEnabled = false
                                WatchPrefs.localProxyEnabled = false
                                WatchLocalProxy.invalidateCache()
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
                                            // 图片/下载 client 是懒汉单例，必须在代理打开之后重建，
                                            // 否则图片仍然走直连（接口正常、缩略图全灰）。
                                            // 不要在启动成功后再重建 client：start() 已经在「端口确认可连」
                                            // 之后重建过，这里再重建一旦瞬时探活失败，会把带代理的 client
                                            // 覆盖成直连（实测就是这样又变成 0 条连接）。
                                            WatchLocalProxy.invalidateCache()
                                            WatchToastBus.show("内核已启动：$port")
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
                        CompactButton(
                            onClick = onOpenNodes,
                            modifier = Modifier.fillMaxWidth(),
                            label = {
                                Text(
                                    text = "代理节点：" + MihomoNodes.selectedProxy.ifEmpty { "未选择" },
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            },
                        )
                    }
                }
                item {
                    CompactButton(
                        onClick = {
                            if (clearing) return@CompactButton
                            if (!confirmClearCache) {
                                confirmClearCache = true
                                return@CompactButton
                            }
                            confirmClearCache = false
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
                        },
                        modifier = Modifier.fillMaxWidth(),
                        colors = if (confirmClearCache) {
                            androidx.wear.compose.material3.ButtonDefaults.filledTonalButtonColors(
                                containerColor = androidx.wear.compose.material3.MaterialTheme.colorScheme.errorContainer,
                            )
                        } else {
                            androidx.wear.compose.material3.ButtonDefaults.filledTonalButtonColors()
                        },
                        label = {
                            Text(
                                text = when {
                                    clearing -> "正在清理缓存…"
                                    confirmClearCache -> "再次点击确认清理"
                                    else -> "清理图片缓存 " + (cacheMb?.let {
                                        String.format(Locale.US, "%.1f MB", it)
                                    } ?: "")
                                },
                                color = if (confirmClearCache) {
                                    androidx.wear.compose.material3.MaterialTheme.colorScheme.onErrorContainer
                                } else {
                                    androidx.compose.ui.graphics.Color.Unspecified
                                },
                                maxLines = 1,
                            )
                        },
                    )
                }
                item {
                    CompactButton(
                        onClick = { showMuteInput = !showMuteInput },
                        modifier = Modifier.fillMaxWidth(),
                        label = {
                            Text(
                                text = "屏蔽标签 (${mutedTags.size})",
                                maxLines = 1,
                            )
                        },
                    )
                }
                if (showMuteInput) {
                    item {
                        androidx.compose.foundation.layout.Column(
                            modifier = Modifier.fillMaxWidth(),
                            verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(6.dp),
                        ) {
                            androidx.compose.foundation.text.BasicTextField(
                                value = newMutedTag,
                                onValueChange = { newMutedTag = it },
                                singleLine = true,
                                textStyle = androidx.wear.compose.material3.MaterialTheme.typography.bodySmall.copy(
                                    color = androidx.wear.compose.material3.MaterialTheme.colorScheme.onSurface,
                                ),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 8.dp, vertical = 6.dp),
                                decorationBox = { inner ->
                                    if (newMutedTag.isEmpty()) {
                                        Text(
                                            text = "输入要屏蔽的标签词…",
                                            style = androidx.wear.compose.material3.MaterialTheme.typography.bodySmall,
                                            color = androidx.wear.compose.material3.MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                    inner()
                                },
                            )
                            CompactButton(
                                onClick = {
                                    val updated = WatchPrefs.addMutedTag(newMutedTag)
                                    mutedTags = updated
                                    WatchUiFlags.mutedTags = updated
                                    if (newMutedTag.trim().isNotEmpty()) {
                                        WatchToastBus.show("已添加屏蔽标签「${newMutedTag.trim()}」")
                                        newMutedTag = ""
                                    }
                                },
                                modifier = Modifier.fillMaxWidth(),
                                label = { Text("添加屏蔽标签") },
                            )
                            mutedTags.forEach { tag ->
                                CompactButton(
                                    onClick = {
                                        val updated = WatchPrefs.removeMutedTag(tag)
                                        mutedTags = updated
                                        WatchUiFlags.mutedTags = updated
                                        WatchToastBus.show("已移除屏蔽标签「$tag」")
                                    },
                                    modifier = Modifier.fillMaxWidth(),
                                    label = { Text("× $tag") },
                                )
                            }
                        }
                    }
                }
                // 可视版本号：之前 versionName/versionCode 从来没随 release 变过，装哪版都显示
                // 「4.9.11-wear1」，出问题根本分不清手上是哪个包。这里直接把 PackageInfo 显示出来。
                item {
                    Text(
                        text = "版本 " + appVersionLabel(context),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(start = 24.dp, end = 24.dp, top = 8.dp),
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
                        onClick = onOpenAccountSwitcher,
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text("切换账号") },
                    )
                }
                item {
                    CompactButton(
                        onClick = {
                            if (confirmLogout) {
                                confirmLogout = false
                                onReLogin()
                            } else {
                                confirmLogout = true
                                WatchToastBus.show("再点一次确认退出登录")
                            }
                        },
                        modifier = Modifier.fillMaxWidth(),
                        colors = if (confirmLogout) {
                            ButtonDefaults.filledTonalButtonColors(
                                containerColor = MaterialTheme.colorScheme.errorContainer,
                            )
                        } else {
                            ButtonDefaults.filledTonalButtonColors()
                        },
                        label = {
                            Text(
                                text = if (confirmLogout) "确认退出登录？（3秒恢复）" else "退出登录",
                                color = if (confirmLogout) {
                                    MaterialTheme.colorScheme.onErrorContainer
                                } else {
                                    MaterialTheme.colorScheme.onSurface
                                },
                            )
                        },
                    )
                }
            }
        }
    }
}


/** 设置页显示的版本号：`versionName (versionCode)`。 */
private fun appVersionLabel(context: Context): String = runCatching {
    val info = context.packageManager.getPackageInfo(context.packageName, 0)
    val code = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.P) {
        info.longVersionCode
    } else {
        @Suppress("DEPRECATION")
        info.versionCode.toLong()
    }
    (info.versionName ?: "?") + " (" + code + ")"
}.getOrDefault("未知")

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
