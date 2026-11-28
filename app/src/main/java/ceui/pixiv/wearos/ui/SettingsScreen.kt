package ceui.pixiv.wearos.ui

import android.content.Context
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.wear.compose.foundation.lazy.ScalingLazyColumn
import androidx.wear.compose.foundation.lazy.rememberScalingLazyListState
import androidx.wear.compose.material3.AppScaffold
import androidx.wear.compose.material3.CompactButton
import androidx.wear.compose.material3.EdgeButton
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.ScreenScaffold
import androidx.wear.compose.material3.Text
import ceui.pixiv.session.SessionManager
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
    var proxyAddress by remember {
        mutableStateOf(WatchPrefs.localProxyAddress.ifBlank { "127.0.0.1:7890" })
    }

    val saveProxy: () -> Unit = {
        WatchPrefs.localProxyAddress = proxyAddress
        WatchPrefs.localProxyEnabled = proxyEnabled
        WatchToastBus.show("已保存，正在重启…")
        ceui.lisa.utils.Common.restart()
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
                            proxyEnabled = !proxyEnabled
                            WatchPrefs.localProxyEnabled = proxyEnabled
                        },
                        modifier = Modifier.fillMaxWidth(),
                        label = {
                            Text("本地代理：" + if (proxyEnabled) "开" else "关")
                        },
                    )
                }
                item {
                    WatchTextField(
                        value = proxyAddress,
                        onValueChange = { proxyAddress = it },
                        placeholder = "127.0.0.1:7890",
                        onSubmit = saveProxy,
                    )
                }
                item {
                    CompactButton(
                        onClick = saveProxy,
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text("保存代理并重启") },
                    )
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
