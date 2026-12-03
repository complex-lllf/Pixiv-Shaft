package ceui.pixiv.wearos.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Delete
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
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
import androidx.wear.compose.material3.Icon
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.ScreenScaffold
import androidx.wear.compose.material3.Text
import ceui.lisa.activities.Shaft
import ceui.lisa.database.AppDatabase
import ceui.lisa.database.UserEntity
import ceui.lisa.utils.GlideUtil
import ceui.lisa.utils.Local
import ceui.pixiv.api.model.AccountResponse
import ceui.pixiv.session.SessionManager
import com.google.gson.Gson
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private data class SavedAccountItem(
    val entity: UserEntity,
    val account: AccountResponse,
    val uid: Long,
    val name: String,
    val loginDate: String,
)

private suspend fun loadSavedAccounts(): List<SavedAccountItem> = withContext(Dispatchers.IO) {
    val ctx = Shaft.getContext()
    val dao = AppDatabase.getAppDatabase(ctx).downloadDao()
    val gson = Shaft.sGson ?: Gson()
    val current = Local.getUser()
    if (current?.user != null && current.user.id > 0L && dao.getUserByUid(current.user.id) == null) {
        Local.persistLoggedInUser(current)
    }
    val fmt = SimpleDateFormat("MM-dd HH:mm", Locale.getDefault())
    dao.getAllUser().orEmpty().mapNotNull { entity ->
        val acc = runCatching { entity.getUser(gson) }.getOrNull() ?: return@mapNotNull null
        val u = acc.user ?: return@mapNotNull null
        if (u.id <= 0L) return@mapNotNull null
        SavedAccountItem(
            entity = entity,
            account = acc,
            uid = u.id,
            name = u.name.orEmpty().ifEmpty { "User ${u.id}" },
            loginDate = if (entity.loginTime > 0L) fmt.format(Date(entity.loginTime)) else "",
        )
    }
}

@Composable
fun AccountSwitcherScreen(
    onAccountSwitched: () -> Unit,
    onAddAccount: () -> Unit,
    onAllLoggedOut: () -> Unit,
    onBack: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val listState = rememberScalingLazyListState(initialCenterItemIndex = 0)
    var accounts by remember { mutableStateOf<List<SavedAccountItem>>(emptyList()) }
    var activeUid by remember { mutableStateOf(SessionManager.loggedInUid) }
    var switchingUid by remember { mutableStateOf<Long?>(null) }
    var pendingDeleteUid by remember { mutableStateOf<Long?>(null) }

    LaunchedEffect(Unit) {
        accounts = loadSavedAccounts()
        activeUid = SessionManager.loggedInUid
    }

    LaunchedEffect(pendingDeleteUid) {
        if (pendingDeleteUid != null) {
            delay(3000L)
            pendingDeleteUid = null
        }
    }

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
                    CompactButton(
                        onClick = onAddAccount,
                        modifier = Modifier.fillMaxWidth(),
                        icon = { Icon(Icons.Filled.Add, contentDescription = null) },
                        label = { Text("添加新账号") },
                    )
                }

                item {
                    Text(
                        text = "已保存账号（${accounts.size}）",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(start = 16.dp, top = 4.dp),
                    )
                }

                items(accounts, key = { it.uid }) { item ->
                    val isCurrent = item.uid == activeUid
                    val isSwitching = switchingUid == item.uid
                    val isConfirmDelete = pendingDeleteUid == item.uid

                    Card(
                        onClick = {
                            if (isCurrent) {
                                WatchToastBus.show("当前正在使用此账号")
                            } else if (switchingUid == null) {
                                switchingUid = item.uid
                                scope.launch {
                                    withContext(Dispatchers.IO) {
                                        item.account.user?.set_login(true)
                                        Local.saveUser(item.account)
                                        val updated = UserEntity().apply {
                                            userID = item.uid
                                            userGson = (Shaft.sGson ?: Gson()).toJson(item.account)
                                            loginTime = System.currentTimeMillis()
                                        }
                                        AppDatabase.getAppDatabase(Shaft.getContext()).downloadDao().insertUser(updated)
                                    }
                                    WatchToastBus.show("已切换至 ${item.name}")
                                    switchingUid = null
                                    onAccountSwitched()
                                }
                            }
                        },
                        modifier = Modifier.fillMaxWidth(),
                        colors = CardDefaults.cardColors(
                            containerColor = if (isCurrent) {
                                MaterialTheme.colorScheme.primaryContainer
                            } else {
                                MaterialTheme.colorScheme.surfaceContainer
                            },
                        ),
                    ) {
                        Column(modifier = Modifier.fillMaxWidth()) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                WatchImage(
                                    model = GlideUtil.getHead(item.account.user),
                                    modifier = Modifier
                                        .size(34.dp)
                                        .clip(CircleShape),
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = item.name,
                                        style = MaterialTheme.typography.titleSmall,
                                        color = if (isCurrent) {
                                            MaterialTheme.colorScheme.onPrimaryContainer
                                        } else {
                                            MaterialTheme.colorScheme.onSurface
                                        },
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    val sub = when {
                                        isSwitching -> "正在切换…"
                                        isCurrent -> "当前使用中 · uid ${item.uid}"
                                        item.loginDate.isNotEmpty() -> "uid ${item.uid} · ${item.loginDate}"
                                        else -> "uid ${item.uid}"
                                    }
                                    Text(
                                        text = sub,
                                        style = MaterialTheme.typography.bodyExtraSmall,
                                        color = if (isCurrent) {
                                            MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.85f)
                                        } else {
                                            MaterialTheme.colorScheme.onSurfaceVariant
                                        },
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                if (isCurrent) {
                                    Icon(
                                        imageVector = Icons.Filled.Check,
                                        contentDescription = "当前账号",
                                        tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                        modifier = Modifier.size(18.dp),
                                    )
                                }
                            }

                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(top = 4.dp),
                                horizontalArrangement = Arrangement.End,
                            ) {
                                CompactButton(
                                    onClick = {
                                        if (isConfirmDelete) {
                                            pendingDeleteUid = null
                                            scope.launch {
                                                val remaining = withContext(Dispatchers.IO) {
                                                    val dao = AppDatabase.getAppDatabase(Shaft.getContext()).downloadDao()
                                                    dao.deleteUser(item.entity)
                                                    loadSavedAccounts()
                                                }
                                                accounts = remaining
                                                WatchToastBus.show("已移除 ${item.name}")
                                                if (isCurrent) {
                                                    val fallback = remaining.firstOrNull()
                                                    if (fallback != null) {
                                                        withContext(Dispatchers.IO) {
                                                            fallback.account.user?.set_login(true)
                                                            Local.saveUser(fallback.account)
                                                        }
                                                        WatchToastBus.show("已自动切至 ${fallback.name}")
                                                        onAccountSwitched()
                                                    } else {
                                                        SessionManager.updateSession(null)
                                                        onAllLoggedOut()
                                                    }
                                                }
                                            }
                                        } else {
                                            pendingDeleteUid = item.uid
                                            WatchToastBus.show("再点一次移除该账号记录")
                                        }
                                    },
                                    colors = if (isConfirmDelete) {
                                        ButtonDefaults.filledTonalButtonColors(
                                            containerColor = MaterialTheme.colorScheme.errorContainer,
                                        )
                                    } else {
                                        ButtonDefaults.filledTonalButtonColors()
                                    },
                                    icon = { Icon(Icons.Filled.Delete, contentDescription = null) },
                                    label = {
                                        Text(
                                            text = if (isConfirmDelete) "确认移除？" else "移除",
                                            color = if (isConfirmDelete) {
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
        }
    }
}
