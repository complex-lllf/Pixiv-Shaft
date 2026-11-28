package ceui.pixiv.wearos

import android.app.Activity
import android.content.Context
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import ceui.lisa.activities.BaseActivity
import ceui.lisa.utils.ReverseImage
import ceui.pixiv.api.model.Illust
import ceui.pixiv.session.SessionManager
import ceui.pixiv.wearos.ui.DetailScreen
import ceui.pixiv.wearos.ui.FeedSource
import ceui.pixiv.wearos.ui.HomeScreen
import ceui.pixiv.wearos.ui.HomeState
import ceui.pixiv.wearos.ui.LoginScreen
import ceui.pixiv.wearos.ui.SearchScreen
import ceui.pixiv.wearos.ui.SourceScreen
import ceui.pixiv.wearos.ui.WatchAppTheme

/**
 * Wear OS 唯一的 Activity —— Jetpack Compose for Wear OS Material 3 全家桶。
 *
 * <p>整条界面链路（首页 / 来源 / 搜索 / 详情 / 登录）都在 Compose 里，页面切换是自己维护的
 * 一个小栈（手表上不需要 Navigation 那么重的图），返回键 / 侧滑返回由 [BackHandler] 兜住。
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
    data object Sources : WatchRoute
    data object Search : WatchRoute
    data class Detail(val illust: Illust) : WatchRoute
}

@Composable
private fun WatchApp() {
    var loggedIn by remember { mutableStateOf(SessionManager.isLoggedIn) }
    val stack = remember { mutableStateListOf<WatchRoute>(WatchRoute.Home) }
    val homeState = remember { HomeState() }
    val context = LocalContext.current

    // 以图搜图：系统图片选择器 → 复制进缓存 → 打开引擎上传页（链路沿用 ReverseImage）。
    val reverseLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent(),
    ) { uri ->
        val activity = context as? Activity
        if (uri != null && activity != null) {
            runCatching {
                ReverseImage.searchFrom(
                    activity,
                    uri,
                    ReverseImage.ReverseProvider.SauceNao,
                    null,
                )
            }
        }
    }

    WatchAppTheme {
        if (!loggedIn) {
            LoginScreen(onLoggedIn = { loggedIn = true })
            return@WatchAppTheme
        }

        BackHandler(enabled = stack.size > 1) {
            stack.removeAt(stack.lastIndex)
        }

        val pop: () -> Unit = { if (stack.size > 1) stack.removeAt(stack.lastIndex) }

        when (val route = stack.last()) {
            WatchRoute.Home -> HomeScreen(
                state = homeState,
                onOpenSource = { stack.add(WatchRoute.Sources) },
                onOpenSearch = { stack.add(WatchRoute.Search) },
                onOpenDetail = { illust -> stack.add(WatchRoute.Detail(illust)) },
            )

            WatchRoute.Sources -> SourceScreen(
                current = homeState.source,
                onPick = { picked: FeedSource ->
                    homeState.source = picked
                    pop()
                },
                onBack = pop,
            )

            WatchRoute.Search -> SearchScreen(
                onOpenDetail = { illust -> stack.add(WatchRoute.Detail(illust)) },
                onReverseSearch = { reverseLauncher.launch("image/*") },
                onBack = pop,
            )

            is WatchRoute.Detail -> DetailScreen(illust = route.illust, onBack = pop)
        }
    }
}
