package ceui.pixiv.wearos.ui

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.wear.compose.foundation.lazy.ScalingLazyColumn
import androidx.wear.compose.foundation.lazy.items
import androidx.wear.compose.foundation.lazy.rememberScalingLazyListState
import androidx.wear.compose.material3.AppScaffold
import androidx.wear.compose.material3.CompactButton
import androidx.wear.compose.material3.EdgeButton
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.ScreenScaffold
import androidx.wear.compose.material3.Text
import ceui.lisa.utils.Params
import ceui.loxia.User
import ceui.pixiv.api.Client
import ceui.pixiv.session.SessionManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

private const val USERS_PAGE_SIZE = 30

/**
 * 已关注画师列表：`/v1/user/following` 按 `offset` 翻页（这个接口的下一页形状是
 * `user_previews`，和 `getNextSimpleUser` 的 `users` 不一致，所以这里用 offset 自己翻）。
 */
@Composable
fun FollowingUsersScreen(
    session: UserListSession,
    onOpenArtist: (Long) -> Unit,
    onBack: () -> Unit,
) {
    val listState = rememberRestoredScroll(session.scroll)
    val scope = rememberCoroutineScope()

    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    suspend fun load(reset: Boolean) {
        if (loading || (!reset && session.finished)) {
            return
        }
        loading = true
        if (reset) {
            error = null
        }
        try {
            val offset = if (reset) null else session.users.size
            val page = Client.appApi.getFollowUser(
                SessionManager.loggedInUid,
                Params.TYPE_PUBLIC,
                offset,
            )
            val pageUsers = page.user_previews.orEmpty().mapNotNull { it.user }
            session.users = if (reset) pageUsers else (session.users + pageUsers).distinctBy { it.id }
            if (pageUsers.isEmpty()) {
                session.finished = true
            }
        } catch (t: Throwable) {
            if (t is CancellationException) throw t
            error = "加载失败：" + (t.message ?: t.javaClass.simpleName)
        }
        loading = false
    }

    // 已经加载过（从别页返回）就不再重来一遍，列表和位置都还在。
    LaunchedEffect(Unit) { if (session.users.isEmpty()) load(true) }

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
                    Text(
                        text = "关注画师",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (loading && session.users.isEmpty()) {
                    item { StatusText("加载中…") }
                }
                error?.let { message ->
                    item { StatusText(message) }
                }
                items(session.users, key = { it.id }) { user ->
                    WatchUserCard(user = user, onClick = { onOpenArtist(user.id) })
                }
                if (!session.finished) {
                    item {
                        CompactButton(
                            onClick = { scope.launch { load(false) } },
                            modifier = Modifier.fillMaxWidth(),
                            label = { Text("加载更多") },
                        )
                    }
                }
            }
        }
    }
}
