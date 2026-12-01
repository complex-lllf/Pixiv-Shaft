package ceui.pixiv.wearos.ui

import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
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
import androidx.wear.compose.material3.Card
import androidx.wear.compose.material3.CardDefaults
import androidx.wear.compose.material3.CompactButton
import androidx.wear.compose.material3.EdgeButton
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.ScreenScaffold
import androidx.wear.compose.material3.Text
import ceui.pixiv.wearos.WatchMihomo
import ceui.pixiv.wearos.WatchPrefs
import java.net.URI
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject

data class MihomoProfile(
    val id: String,
    val type: String, // "sub" | "local"
    val name: String,
    val url: String = "",
    val updatedAt: String = "",
)

private fun loadProfiles(): List<MihomoProfile> = runCatching {
    val arr = JSONArray(WatchPrefs.mihomoProfilesJson)
    val list = (0 until arr.length()).mapNotNull { idx ->
        val obj = arr.optJSONObject(idx) ?: return@mapNotNull null
        val id = obj.optString("id").trim()
        val name = obj.optString("name").trim()
        if (id.isEmpty() || name.isEmpty()) return@mapNotNull null
        MihomoProfile(
            id = id,
            type = obj.optString("type", "sub"),
            name = name,
            url = obj.optString("url"),
            updatedAt = obj.optString("updatedAt"),
        )
    }.toMutableList()

    val legacyUrl = WatchPrefs.mihomoSubUrl.trim()
    if (legacyUrl.isNotEmpty() && list.none { it.type == "sub" && it.url == legacyUrl }) {
        val host = runCatching { URI(legacyUrl).host.orEmpty() }.getOrDefault("在线订阅")
        val item = MihomoProfile(
            id = WatchPrefs.mihomoActiveProfileId.ifEmpty { UUID.randomUUID().toString() },
            type = "sub",
            name = host.ifEmpty { "在线订阅" },
            url = legacyUrl,
        )
        list.add(0, item)
        saveProfiles(list)
    }
    val curSrc = WatchPrefs.mihomoConfigSource.trim()
    if (curSrc.isNotEmpty() && !curSrc.startsWith("http") && list.none { it.type == "local" && it.name == curSrc }) {
        val localItem = MihomoProfile(
            id = WatchPrefs.mihomoActiveProfileId.ifEmpty { UUID.randomUUID().toString() },
            type = "local",
            name = curSrc,
            updatedAt = SimpleDateFormat("MM-dd HH:mm", Locale.getDefault()).format(Date()),
        )
        list.add(0, localItem)
        WatchPrefs.mihomoActiveProfileId = localItem.id
        saveProfiles(list)
    }
    list
}.getOrDefault(emptyList())

private fun saveProfiles(list: List<MihomoProfile>) {
    val arr = JSONArray()
    list.forEach { p ->
        arr.put(
            JSONObject().apply {
                put("id", p.id)
                put("type", p.type)
                put("name", p.name)
                put("url", p.url)
                put("updatedAt", p.updatedAt)
            },
        )
    }
    WatchPrefs.mihomoProfilesJson = arr.toString()
}

private fun nowLabel(): String = SimpleDateFormat("MM-dd HH:mm", Locale.getDefault()).format(Date())

private fun queryDisplayName(context: android.content.Context, uri: Uri): String {
    runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) {
                val name = c.getString(0)?.trim().orEmpty()
                if (name.isNotEmpty()) return name
            }
        }
    }
    return uri.lastPathSegment?.substringAfterLast('/')?.ifEmpty { "local-config.yaml" } ?: "local-config.yaml"
}

@Composable
fun ProfileManagerScreen(
    onOpenSafFallback: () -> Unit,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val listState = rememberScalingLazyListState(initialCenterItemIndex = 0)

    var profiles by remember { mutableStateOf(loadProfiles()) }
    var activeId by remember { mutableStateOf(WatchPrefs.mihomoActiveProfileId) }
    var currentSource by remember { mutableStateOf(WatchPrefs.mihomoConfigSource) }
    var busyId by remember { mutableStateOf<String?>(null) }

    var showAddSub by remember { mutableStateOf(false) }
    var newName by remember { mutableStateOf("") }
    var newUrl by remember { mutableStateOf("") }
    var addingSub by remember { mutableStateOf(false) }

    fun refreshOnlineProfile(profile: MihomoProfile) {
        if (busyId != null || profile.type != "sub") return
        busyId = profile.id
        scope.launch {
            WatchMihomo.refreshUrlProfile(context, profile.url, profile.id, profile.name)
                .onSuccess { port ->
                    val updated = profiles.map {
                        if (it.id == profile.id) it.copy(updatedAt = nowLabel()) else it
                    }
                    profiles = updated
                    saveProfiles(updated)
                    activeId = profile.id
                    currentSource = profile.name
                    WatchToastBus.show("已刷新并启用「${profile.name}」($port)")
                }
                .onFailure {
                    WatchToastBus.show("刷新失败：" + (it.message ?: "网络错误"))
                }
            busyId = null
        }
    }

    fun switchToProfile(profile: MihomoProfile) {
        if (busyId != null) return
        if (WatchMihomo.hasCachedProfile(context, profile.id)) {
            busyId = profile.id
            scope.launch {
                WatchMihomo.activateCachedProfile(context, profile.id, profile.name)
                    .onSuccess { port ->
                        activeId = profile.id
                        currentSource = profile.name
                        WatchToastBus.show("已切换至「${profile.name}」($port)")
                    }
                    .onFailure {
                        if (profile.type == "sub") {
                            busyId = null
                            refreshOnlineProfile(profile)
                            return@onFailure
                        }
                        WatchToastBus.show("切换失败：" + (it.message ?: "文件损坏"))
                    }
                busyId = null
            }
        } else if (profile.type == "sub") {
            refreshOnlineProfile(profile)
        } else {
            WatchToastBus.show("本地缓存已丢失，请重新添加")
        }
    }

    val localFileLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri: Uri? ->
        if (uri != null) {
            val fileName = queryDisplayName(context, uri)
            val id = "local_" + UUID.randomUUID().toString().take(8)
            scope.launch {
                WatchMihomo.importLocalProfile(context, uri, id, fileName)
                    .onSuccess { port ->
                        val item = MihomoProfile(
                            id = id,
                            type = "local",
                            name = fileName,
                            updatedAt = nowLabel(),
                        )
                        val nextList = listOf(item) + profiles
                        profiles = nextList
                        saveProfiles(nextList)
                        activeId = id
                        currentSource = fileName
                        WatchToastBus.show("已导入「$fileName」($port)")
                    }
                    .onFailure {
                        WatchToastBus.show("导入失败：" + (it.message ?: "格式错误"))
                    }
            }
        }
    }

    val activeProfile = profiles.firstOrNull { it.id == activeId }

    AppScaffold {
        ScreenScaffold(
            scrollState = listState,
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
                    Card(
                        onClick = {
                            if (activeProfile?.type == "sub") {
                                refreshOnlineProfile(activeProfile)
                            }
                        },
                        modifier = Modifier.fillMaxWidth(),
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                        ),
                    ) {
                        Column(modifier = Modifier.fillMaxWidth()) {
                            val typeTag = when (activeProfile?.type) {
                                "sub" -> "当前激活 · 在线订阅"
                                "local" -> "当前激活 · 本地文件"
                                else -> "当前激活配置"
                            }
                            Text(
                                text = typeTag,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary,
                            )
                            Text(
                                text = currentSource.ifEmpty { "尚未配置任何节点文件" },
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(top = 2.dp),
                            )
                            if (activeProfile != null) {
                                val hint = buildString {
                                    if (activeProfile.updatedAt.isNotEmpty()) append("更新于 ${activeProfile.updatedAt}")
                                    if (activeProfile.type == "sub") {
                                        if (isNotEmpty()) append(" · ")
                                        append("点击卡片立即刷新")
                                    }
                                }
                                if (hint.isNotEmpty()) {
                                    Text(
                                        text = hint,
                                        style = MaterialTheme.typography.bodyExtraSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.padding(top = 2.dp),
                                    )
                                }
                            }
                        }
                    }
                }

                item {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
                    ) {
                        CompactButton(
                            onClick = { showAddSub = !showAddSub },
                            colors = if (showAddSub) ButtonDefaults.buttonColors() else ButtonDefaults.filledTonalButtonColors(),
                            label = { Text(if (showAddSub) "收起" else "+ 订阅") },
                        )
                        CompactButton(
                            onClick = { onOpenSafFallback() },
                            label = { Text("+ 本地配置") },
                        )
                    }
                }

                if (showAddSub) {
                    item {
                        WatchTextField(
                            value = newName,
                            onValueChange = { newName = it },
                            placeholder = "配置备注名（可选）",
                            onSubmit = {},
                            imeActionSubmits = false,
                        )
                    }
                    item {
                        WatchTextField(
                            value = newUrl,
                            onValueChange = { newUrl = it },
                            placeholder = "粘贴 Clash 订阅链接",
                            onSubmit = {},
                            imeActionSubmits = false,
                        )
                    }
                    item {
                        CompactButton(
                            onClick = {
                                val cleanUrl = newUrl.trim()
                                if (!addingSub && cleanUrl.isNotEmpty()) {
                                    addingSub = true
                                    val id = "sub_" + UUID.randomUUID().toString().take(8)
                                    val host = runCatching { URI(cleanUrl).host.orEmpty() }.getOrDefault("")
                                    val finalName = newName.trim().ifEmpty { host.ifEmpty { "订阅 ${profiles.size + 1}" } }
                                    scope.launch {
                                        WatchMihomo.refreshUrlProfile(context, cleanUrl, id, finalName)
                                            .onSuccess { port ->
                                                val item = MihomoProfile(
                                                    id = id,
                                                    type = "sub",
                                                    name = finalName,
                                                    url = cleanUrl,
                                                    updatedAt = nowLabel(),
                                                )
                                                val nextList = listOf(item) + profiles
                                                profiles = nextList
                                                saveProfiles(nextList)
                                                activeId = id
                                                currentSource = finalName
                                                newName = ""
                                                newUrl = ""
                                                showAddSub = false
                                                WatchToastBus.show("已保存并启用（端口 $port）")
                                            }
                                            .onFailure {
                                                WatchToastBus.show("拉取失败：" + (it.message ?: "链接无效"))
                                            }
                                        addingSub = false
                                    }
                                }
                            },
                            modifier = Modifier.fillMaxWidth(),
                            colors = ButtonDefaults.buttonColors(),
                            label = { Text(if (addingSub) "正在拉取…" else "保存并立即启用") },
                        )
                    }
                }

                if (profiles.isNotEmpty()) {
                    item {
                        Text(
                            text = "全部配置",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(start = 16.dp, top = 4.dp),
                        )
                    }
                }

                items(profiles, key = { it.id }) { item ->
                    val isSelected = item.id == activeId
                    val isBusy = busyId == item.id
                    Card(
                        onClick = { switchToProfile(item) },
                        modifier = Modifier.fillMaxWidth(),
                        colors = CardDefaults.cardColors(
                            containerColor = if (isSelected) {
                                MaterialTheme.colorScheme.primaryContainer
                            } else {
                                MaterialTheme.colorScheme.surfaceContainer
                            },
                        ),
                    ) {
                        Column(modifier = Modifier.fillMaxWidth()) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                val badge = if (item.type == "sub") "[订阅]" else "[本地]"
                                Text(
                                    text = (if (isSelected) "✓ " else "") + "$badge ${item.name}",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = if (isSelected) {
                                        MaterialTheme.colorScheme.onPrimaryContainer
                                    } else {
                                        MaterialTheme.colorScheme.onSurface
                                    },
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f),
                                )
                            }
                            val subLine = when {
                                isBusy -> "正在处理…"
                                item.type == "sub" -> item.url
                                item.updatedAt.isNotEmpty() -> "导入于 ${item.updatedAt}"
                                else -> "本地 YAML 缓存"
                            }
                            Text(
                                text = subLine,
                                style = MaterialTheme.typography.bodyExtraSmall,
                                color = if (isSelected) {
                                    MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f)
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(top = 2.dp),
                            )
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(top = 4.dp),
                                horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.End),
                            ) {
                                if (item.type == "sub") {
                                    CompactButton(
                                        onClick = { refreshOnlineProfile(item) },
                                        label = { Text("刷新") },
                                    )
                                }
                                CompactButton(
                                    onClick = {
                                        WatchMihomo.deleteCachedProfile(context, item.id)
                                        val nextList = profiles.filterNot { it.id == item.id }
                                        profiles = nextList
                                        saveProfiles(nextList)
                                        if (activeId == item.id || WatchPrefs.mihomoConfigSource == item.name) {
                                            activeId = ""
                                            currentSource = ""
                                            WatchPrefs.mihomoActiveProfileId = ""
                                            WatchPrefs.mihomoConfigSource = ""
                                            WatchPrefs.mihomoSubUrl = ""
                                            runCatching {
                                                java.io.File(java.io.File(context.filesDir, "mihomo"), "config.yaml").delete()
                                            }
                                        }
                                        WatchToastBus.show("已移除配置「${item.name}」")
                                    },
                                    label = { Text("删除") },
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
