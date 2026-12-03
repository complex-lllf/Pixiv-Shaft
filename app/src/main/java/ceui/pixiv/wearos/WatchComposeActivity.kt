package ceui.pixiv.wearos

import android.content.Context
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import ceui.lisa.activities.BaseActivity
import ceui.pixiv.api.model.Illust
import ceui.pixiv.session.SessionManager
import ceui.pixiv.wearos.ui.ArtistScreen
import ceui.pixiv.wearos.ui.DetailScreen
import ceui.pixiv.wearos.ui.FeedSource
import ceui.pixiv.wearos.ui.FilePickerScreen
import ceui.pixiv.wearos.ui.FollowingUsersScreen
import ceui.pixiv.wearos.ui.HistoryScreen
import ceui.pixiv.wearos.ui.HomeScreen
import ceui.pixiv.wearos.ui.HomeState
import ceui.pixiv.wearos.ui.IllustListSession
import ceui.pixiv.wearos.ui.ImageViewerScreen
import ceui.pixiv.wearos.ui.LoginScreen
import ceui.pixiv.wearos.ui.MihomoNodesScreen
import ceui.pixiv.wearos.ui.ProfileScreen
import ceui.pixiv.wearos.ui.RelatedScreen
import ceui.pixiv.wearos.ui.SearchScreen
import ceui.pixiv.wearos.ui.SearchSession
import ceui.pixiv.wearos.ui.SeriesScreen
import ceui.pixiv.wearos.ui.SettingsScreen
import ceui.pixiv.wearos.ui.AccountSwitcherScreen
import ceui.pixiv.wearos.ui.ProfileManagerScreen
import ceui.pixiv.wearos.ui.UserListSession
import ceui.pixiv.wearos.ui.WatchAppTheme
import ceui.pixiv.wearos.ui.WatchToastBus
import ceui.pixiv.wearos.ui.WatchToastHost

/**
 * Wear OS 唯一的 Activity —— 全部界面都是 Jetpack Compose for Wear OS Material 3。
 *
 * <p>页面切换是内存里的一个小路由栈（手表上不需要 Navigation 那种图），返回键 / 侧滑返回由
 * [BackHandler] 兜住；全局提示浮层 [WatchToastHost] 挂在这一层，任何页面都能弹。
 */
class WatchComposeActivity : ComponentActivity() {

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(BaseActivity.applyWatchUiScale(newBase))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { WatchApp() }
    }
}

/** 手表端的路由。作品对象直接在内存里传，不走 Intent / Serializable。 */
sealed interface WatchRoute {
    data object Home : WatchRoute
    data class Search(
        val word: String = "",
        val session: SearchSession = SearchSession(),
    ) : WatchRoute
    data class Detail(val illust: Illust) : WatchRoute
    data class Viewer(val illust: Illust) : WatchRoute
    data object Profile : WatchRoute
    data object History : WatchRoute
    data object Settings : WatchRoute
    data object MihomoNodes : WatchRoute
    data object FilePicker : WatchRoute
    data object ProfileManager : WatchRoute
    data object AccountSwitcher : WatchRoute
    data object AddAccount : WatchRoute
    data class FollowingUsers(val session: UserListSession = UserListSession()) : WatchRoute
    data class Artist(
        val userId: Long,
        val session: IllustListSession = IllustListSession(),
    ) : WatchRoute
    data class Related(
        val illustId: Long,
        val session: IllustListSession = IllustListSession(),
    ) : WatchRoute
    data class Series(
        val seriesId: Long,
        val session: IllustListSession = IllustListSession(),
    ) : WatchRoute
}

@Composable
private fun WatchApp() {
    var loggedIn by remember { mutableStateOf(SessionManager.isLoggedIn) }
    val stack = remember { mutableStateListOf<WatchRoute>(WatchRoute.Home) }
    val homeState = remember { HomeState() }
    val toastState = WatchToastBus.state

    // 上次启动的内核可能还在跑（App 重启不影响子进程），开屏探一次控制口。
    // 注意：这里**不要**自动关掉代理开关 —— 探活只是刷新 UI 状态；
    // 代理是否真的挂上由 WatchLocalProxy.proxyOrNull() 的端口探测决定（探不到就跳过代理走直连）。
    androidx.compose.runtime.LaunchedEffect(Unit) {
        ceui.pixiv.wearos.WatchMihomo.refreshRunningState()
    }

    WatchAppTheme {
        Box(modifier = Modifier.fillMaxSize()) {
            if (!loggedIn) {
                LoginScreen(
                    onLoggedIn = {
                        homeState.source = FeedSource.RECOMMEND
                        homeState.feed.reset()
                        stack.clear()
                        stack.add(WatchRoute.Home)
                        loggedIn = true
                    },
                )
            } else {
                BackHandler(enabled = stack.size > 1) {
                    stack.removeAt(stack.lastIndex)
                }
                val pop: () -> Unit = { if (stack.size > 1) stack.removeAt(stack.lastIndex) }
                val push: (WatchRoute) -> Unit = { route -> stack.add(route) }
                val backToHome: () -> Unit = {
                    stack.clear()
                    stack.add(WatchRoute.Home)
                }

                when (val route = stack.last()) {
                    WatchRoute.Home -> HomeScreen(
                        state = homeState,
                        onOpenSearch = { push(WatchRoute.Search()) },
                        onOpenProfile = { push(WatchRoute.Profile) },
                        onOpenDetail = { illust -> push(WatchRoute.Detail(illust)) },
                    )

                    is WatchRoute.Search -> SearchScreen(
                        initialWord = route.word,
                        session = route.session,
                        onOpenDetail = { illust -> push(WatchRoute.Detail(illust)) },
                        onOpenArtist = { userId -> push(WatchRoute.Artist(userId)) },
                        onBack = pop,
                    )

                    is WatchRoute.Detail -> DetailScreen(
                        illust = route.illust,
                        onBack = pop,
                        onOpenViewer = { enriched -> push(WatchRoute.Viewer(enriched)) },
                        onOpenArtist = { userId -> push(WatchRoute.Artist(userId)) },
                        onOpenTag = { tag -> push(WatchRoute.Search(tag)) },
                        onOpenRelated = { push(WatchRoute.Related(route.illust.id)) },
                        onOpenSeries = { seriesId -> push(WatchRoute.Series(seriesId)) },
                    )

                    is WatchRoute.Viewer -> ImageViewerScreen(
                        illust = route.illust,
                        onBack = pop,
                    )

                    WatchRoute.Profile -> ProfileScreen(
                        onOpenBookmarks = {
                            homeState.source = FeedSource.BOOKMARK
                            backToHome()
                        },
                        onOpenFollowingUsers = { push(WatchRoute.FollowingUsers()) },
                        onOpenHistory = { push(WatchRoute.History) },
                        onOpenAccountSwitcher = { push(WatchRoute.AccountSwitcher) },
                        onOpenSettings = { push(WatchRoute.Settings) },
                        onLoggedOut = {
                            homeState.feed.reset()
                            homeState.source = FeedSource.RECOMMEND
                            backToHome()
                            loggedIn = false
                        },
                        onBack = pop,
                    )

                    WatchRoute.History -> HistoryScreen(
                        onOpenDetail = { illust -> push(WatchRoute.Detail(illust)) },
                        onBack = pop,
                    )

                    WatchRoute.Settings -> SettingsScreen(
                        onReLogin = {
                            SessionManager.updateSession(null)
                            homeState.feed.reset()
                            homeState.source = FeedSource.RECOMMEND
                            backToHome()
                            loggedIn = false
                        },
                        onOpenNodes = { push(WatchRoute.MihomoNodes) },
                        onOpenFilePicker = { push(WatchRoute.FilePicker) },
                        onOpenProfileManager = { push(WatchRoute.ProfileManager) },
                        onOpenAccountSwitcher = { push(WatchRoute.AccountSwitcher) },
                        onBack = pop,
                    )

                    WatchRoute.AccountSwitcher -> AccountSwitcherScreen(
                        onAccountSwitched = {
                            homeState.feed.reset()
                            homeState.source = FeedSource.RECOMMEND
                            backToHome()
                        },
                        onAddAccount = { push(WatchRoute.AddAccount) },
                        onAllLoggedOut = {
                            homeState.feed.reset()
                            homeState.source = FeedSource.RECOMMEND
                            backToHome()
                            loggedIn = false
                        },
                        onBack = pop,
                    )

                    WatchRoute.AddAccount -> LoginScreen(
                        onLoggedIn = {
                            homeState.feed.reset()
                            homeState.source = FeedSource.RECOMMEND
                            backToHome()
                        },
                        onCancel = pop,
                    )

                    WatchRoute.MihomoNodes -> MihomoNodesScreen(onBack = pop)

                    WatchRoute.FilePicker -> FilePickerScreen(
                        onPicked = { pop() },
                        onBack = pop,
                    )

                    WatchRoute.ProfileManager -> ProfileManagerScreen(
                        onOpenSafFallback = { push(WatchRoute.FilePicker) },
                        onBack = pop,
                    )

                    is WatchRoute.FollowingUsers -> FollowingUsersScreen(
                        session = route.session,
                        onOpenArtist = { userId -> push(WatchRoute.Artist(userId)) },
                        onBack = pop,
                    )

                    is WatchRoute.Artist -> ArtistScreen(
                        userId = route.userId,
                        session = route.session,
                        onOpenDetail = { illust -> push(WatchRoute.Detail(illust)) },
                        onBack = pop,
                    )

                    is WatchRoute.Related -> RelatedScreen(
                        illustId = route.illustId,
                        session = route.session,
                        onOpenDetail = { illust -> push(WatchRoute.Detail(illust)) },
                        onBack = pop,
                    )

                    is WatchRoute.Series -> SeriesScreen(
                        seriesId = route.seriesId,
                        session = route.session,
                        onOpenDetail = { illust -> push(WatchRoute.Detail(illust)) },
                        onBack = pop,
                    )
                }
            }

            WatchToastHost(toastState)
        }
    }
}
