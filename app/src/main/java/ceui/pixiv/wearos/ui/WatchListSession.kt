package ceui.pixiv.wearos.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.wear.compose.foundation.lazy.ScalingLazyListState
import ceui.loxia.User
import ceui.pixiv.api.model.RelatedTag

/**
 * 列表滚动位置记忆。
 *
 * <p>手表端的页面切换是「换掉整棵 Compose 子树」（`WatchRoute` 栈），列表页离开组合时
 * `rememberScalingLazyListState()` 会连同位置一起被丢掉，于是从详情页返回就弹回顶部。
 *
 * <p>这里把位置记在**路由对象**上（跟着页面栈一起活着）：离开时 [save]，回来时 [newState]
 * 用记下的中心项重建一个 state。注意用 `centerItemIndex` 而不是第一可见项 ——
 * ScalingLazyColumn 的定位语义是「哪一项在圆心」。
 */
class WatchScrollMemory {

    private var centerIndex = 0
    private var centerOffset = 0

    /** 切来源 / 换榜单 / 提交新搜索词时归零。 */
    fun reset() {
        centerIndex = 0
        centerOffset = 0
    }

    fun save(state: ScalingLazyListState) {
        centerIndex = state.centerItemIndex.coerceAtLeast(0)
        centerOffset = state.centerItemScrollOffset
    }

    fun newState(): ScalingLazyListState = ScalingLazyListState(centerIndex, centerOffset)
}

/**
 * 拿到一个「退出页面会记住位置」的列表 state。
 *
 * <p>`remember(memory)` 的 key 是 memory 本身：同一路由再次进入时 memory 是同一个对象，
 * 于是重建出来的 state 停在原处。
 */
@Composable
fun rememberRestoredScroll(memory: WatchScrollMemory): ScalingLazyListState {
    val state = remember(memory) { memory.newState() }
    DisposableEffect(memory) {
        onDispose { memory.save(state) }
    }
    return state
}

/** 作品列表页（搜索 / 画师 / 相关 / 系列）的会话：滚动位置 + 已加载的数据。 */
class IllustListSession {
    val scroll = WatchScrollMemory()
    val feed = IllustFeedState()
}

/** 搜索页会话：除了列表和位置，还记住输入框、范围、排序（返回后不重来一遍）。 */
class SearchSession {
    val scroll = WatchScrollMemory()
    val feed = IllustFeedState()
    var searchMode by mutableStateOf(SearchMode.ILLUST)
    var users by mutableStateOf<List<ceui.loxia.User>>(emptyList())
    var userNextUrl by mutableStateOf<String?>(null)
    var userLoading by mutableStateOf(false)
    var userLoadingMore by mutableStateOf(false)
    var userError by mutableStateOf<String?>(null)
    var userFinished by mutableStateOf(false)
    var keyword by mutableStateOf("")
    var target by mutableStateOf(SearchTargetOption.PARTIAL)
    var sort by mutableStateOf(SortOption.NEWEST)

    /** 上一个真正提交搜索的词：输入框内容与它一致时不再弹「相关标签」。 */
    var submitted by mutableStateOf("")

    /** 最近一次搜索接口回的相关标签（搜索页直接展示，点一下换个标签再搜）。 */
    var relatedTags by mutableStateOf<List<RelatedTag>>(emptyList())

    /**
     * 「选标签」页选好的词，回搜索页时由 [SearchScreen] 追加进输入框并清空。
     *
     * <p>用 SnapshotStateList 而不是回调：选标签页是压在搜索页上面的一层路由，
     * 它直接往会话里丢结果，搜索页重新组合时就看到了，不用在路由里传函数。
     */
    val selectedTags = mutableStateListOf<String>()
}

/** 关注画师列表会话（`offset` 翻页，数据自己存着）。 */
class UserListSession {
    val scroll = WatchScrollMemory()
    var users by mutableStateOf<List<User>>(emptyList())
    var finished by mutableStateOf(false)
}
