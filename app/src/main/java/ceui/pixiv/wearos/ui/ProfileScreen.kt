package ceui.pixiv.wearos.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ExitToApp
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.wear.compose.foundation.lazy.ScalingLazyColumn
import androidx.wear.compose.foundation.lazy.rememberScalingLazyListState
import androidx.wear.compose.material3.AlertDialog
import androidx.wear.compose.material3.AppScaffold
import androidx.wear.compose.material3.CompactButton
import androidx.wear.compose.material3.EdgeButton
import androidx.wear.compose.material3.Icon
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.ScreenScaffold
import androidx.wear.compose.material3.Text
import ceui.lisa.utils.GlideUtil
import ceui.pixiv.session.SessionManager

/** “我的”：账号信息 + 收藏 / 关注画师 / 设置 / 退出登录。 */
@Composable
fun ProfileScreen(
    onOpenBookmarks: () -> Unit,
    onOpenFollowingUsers: () -> Unit,
    onOpenHistory: () -> Unit = {},
    onOpenAccountSwitcher: () -> Unit = {},
    onOpenSettings: () -> Unit,
    onLoggedOut: () -> Unit,
    onBack: () -> Unit,
) {
    val listState = rememberScalingLazyListState(initialCenterItemIndex = 0)
    val user = SessionManager.loggedInUser
    var confirming by remember { mutableStateOf(false) }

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
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 24.dp, vertical = 2.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        if (user != null) {
                            WatchImage(
                                model = GlideUtil.getHead(user),
                                modifier = Modifier
                                    .size(56.dp)
                                    .clip(CircleShape),
                            )
                        }
                        Text(
                            text = user?.name.orEmpty(),
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(top = 4.dp),
                        )
                        Text(
                            text = "uid " + SessionManager.loggedInUid,
                            style = MaterialTheme.typography.bodyExtraSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }

                item {
                    CompactButton(
                        onClick = onOpenBookmarks,
                        modifier = Modifier.fillMaxWidth(),
                        icon = { Icon(Icons.Filled.Favorite, contentDescription = null) },
                        label = { Text("我的收藏") },
                    )
                }
                item {
                    CompactButton(
                        onClick = onOpenFollowingUsers,
                        modifier = Modifier.fillMaxWidth(),
                        icon = { Icon(Icons.Filled.Person, contentDescription = null) },
                        label = { Text("关注画师") },
                    )
                }
                item {
                    CompactButton(
                        onClick = onOpenHistory,
                        modifier = Modifier.fillMaxWidth(),
                        icon = { Icon(Icons.Filled.History, contentDescription = null) },
                        label = { Text("浏览历史") },
                    )
                }
                item {
                    CompactButton(
                        onClick = onOpenAccountSwitcher,
                        modifier = Modifier.fillMaxWidth(),
                        icon = { Icon(Icons.Filled.SwapHoriz, contentDescription = null) },
                        label = { Text("切换账号") },
                    )
                }
                item {
                    CompactButton(
                        onClick = onOpenSettings,
                        modifier = Modifier.fillMaxWidth(),
                        icon = { Icon(Icons.Filled.Settings, contentDescription = null) },
                        label = { Text("设置") },
                    )
                }
                item {
                    CompactButton(
                        onClick = { confirming = true },
                        modifier = Modifier.fillMaxWidth(),
                        icon = { Icon(Icons.Filled.ExitToApp, contentDescription = null) },
                        label = { Text("退出登录") },
                    )
                }
            }
        }
    }

    if (confirming) {
        AlertDialog(
            visible = true,
            onDismissRequest = { confirming = false },
            title = { Text("退出登录") },
            text = {
                Text(
                    text = "退出当前账号后需重新登录方可继续浏览，确认退出？",
                    style = MaterialTheme.typography.bodySmall,
                )
            },
            confirmButton = {
                CompactButton(
                    onClick = {
                        confirming = false
                        SessionManager.updateSession(null)
                        onLoggedOut()
                    },
                    label = { Text("确认退出") },
                )
            },
            dismissButton = {
                CompactButton(
                    onClick = { confirming = false },
                    label = { Text("取消") },
                )
            },
        )
    }
}
