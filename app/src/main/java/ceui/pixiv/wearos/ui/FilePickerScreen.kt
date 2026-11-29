package ceui.pixiv.wearos.ui

import android.os.Environment
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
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
import androidx.wear.compose.material3.CompactButton
import androidx.wear.compose.material3.EdgeButton
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.ScreenScaffold
import androidx.wear.compose.material3.ScrollIndicator
import androidx.wear.compose.material3.Text
import ceui.pixiv.wearos.WatchMihomo
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * App 内置的文件浏览器（只用来挑 mihomo 的 YAML）。
 *
 * <p>为什么必须有这个：Wear OS 上没有 DocumentsUI，`ACTION_OPEN_DOCUMENT` 会被系统解析到
 * `com.google.android.wearable.frameworkpackagestubs` 的空壳 Activity，点了没有任何反应 ——
 * 手表上根本选不到文件。所以自己列目录：`/sdcard/Download` 起，能进目录、能选 `.yaml`。
 *
 * <p>读 `/sdcard` 需要「所有文件访问」（MANAGE_EXTERNAL_STORAGE）；没授权时本页给出授权入口，
 * 也给 adb 兜底命令的提示。
 */
@Composable
fun FilePickerScreen(
    onPicked: (String) -> Unit,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val listState = rememberScalingLazyListState(initialCenterItemIndex = 0)

    var granted by remember { mutableStateOf(WatchMihomo.hasAllFilesAccess()) }
    var currentDir by remember { mutableStateOf(defaultDir()) }
    var entries by remember { mutableStateOf<List<File>>(emptyList()) }
    var error by remember { mutableStateOf<String?>(null) }
    var importing by remember { mutableStateOf(false) }

    LaunchedEffect(currentDir, granted) {
        if (!granted) {
            entries = emptyList()
            return@LaunchedEffect
        }
        val result = withContext(Dispatchers.IO) {
            runCatching {
                val all = currentDir.listFiles()?.toList().orEmpty()
                val dirs = all.filter { it.isDirectory && !it.name.startsWith(".") }
                    .sortedBy { it.name.lowercase() }
                val files = all.filter { it.isFile && it.name.startsWith(".").not() && isConfigLike(it) }
                    .sortedBy { it.name.lowercase() }
                dirs + files
            }
        }
        result
            .onSuccess {
                entries = it
                error = null
            }
            .onFailure { error = it.message ?: "读目录失败" }
    }

    AppScaffold {
        ScreenScaffold(
            scrollState = listState,
            scrollIndicator = { ScrollIndicator(state = listState) },
            edgeButton = {
                EdgeButton(onClick = onBack) { Text("返回") }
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
                        text = currentDir.absolutePath,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(horizontal = 22.dp),
                    )
                }

                if (!granted) {
                    item {
                        Text(
                            text = "需要「所有文件访问」权限才能列出手表里的 YAML。" +
                                "点下面的按钮授权；系统没有这个设置页时，用 adb：\n" +
                                "adb shell appops set ceui.pixiv.pshaft MANAGE_EXTERNAL_STORAGE allow",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 22.dp, vertical = 4.dp),
                        )
                    }
                    item {
                        CompactButton(
                            onClick = {
                                val intent = WatchMihomo.allFilesAccessIntent(context)
                                if (intent != null) {
                                    runCatching { context.startActivity(intent) }
                                        .onFailure { WatchToastBus.show("系统没有授权页，请用 adb") }
                                } else {
                                    WatchToastBus.show("系统没有授权页，请用 adb")
                                }
                            },
                            modifier = Modifier.fillMaxWidth(),
                            label = { Text("打开授权页") },
                        )
                    }
                    item {
                        CompactButton(
                            onClick = { granted = WatchMihomo.hasAllFilesAccess() },
                            modifier = Modifier.fillMaxWidth(),
                            label = { Text("重新检查权限") },
                        )
                    }
                } else {
                    item {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            val parent = currentDir.parentFile
                            if (parent != null && parent.canRead()) {
                                CompactButton(
                                    onClick = { currentDir = parent },
                                    label = { Text("上级目录") },
                                )
                            }
                            CompactButton(
                                onClick = { currentDir = defaultDir() },
                                label = { Text("回到 Download") },
                            )
                        }
                    }

                    if (error != null) {
                        item {
                            Text(
                                text = "读不了这个目录：" + error,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error,
                                modifier = Modifier.padding(horizontal = 22.dp),
                            )
                        }
                    } else if (entries.isEmpty()) {
                        item {
                            Text(
                                text = "这里没有 YAML。用 adb 推一份到 /sdcard/Download：\n" +
                                    "adb push 配置.yaml /sdcard/Download/",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 22.dp, vertical = 4.dp),
                            )
                        }
                    }

                    items(entries, key = { it.absolutePath }) { file ->
                        val isDir = file.isDirectory
                        CompactButton(
                            onClick = {
                                if (isDir) {
                                    currentDir = file
                                } else if (!importing) {
                                    importing = true
                                    scope.launch {
                                        WatchMihomo.importFromFile(context, file)
                                            .onSuccess { port ->
                                                WatchToastBus.show("已导入 " + file.name + "，端口 " + port)
                                                onPicked(file.name)
                                            }
                                            .onFailure {
                                                WatchToastBus.show("导入失败：" + (it.message ?: "未知错误"))
                                            }
                                        importing = false
                                    }
                                }
                            },
                            modifier = Modifier.fillMaxWidth(),
                            label = {
                                Text(
                                    text = if (isDir) file.name + "/" else file.name,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            },
                        )
                    }
                }
            }
        }
    }
}

/** 默认打开 `/sdcard/Download`（没有就退回 `/sdcard`）。 */
private fun defaultDir(): File {
    val download = File(Environment.getExternalStorageDirectory(), "Download")
    return if (download.isDirectory) download else Environment.getExternalStorageDirectory()
}

/** 只列可能的配置文件，避免几十个图片/日志把列表刷满。 */
private fun isConfigLike(file: File): Boolean {
    val name = file.name.lowercase()
    return name.endsWith(".yaml") || name.endsWith(".yml") || name.endsWith(".conf") ||
        name.endsWith(".txt")
}
