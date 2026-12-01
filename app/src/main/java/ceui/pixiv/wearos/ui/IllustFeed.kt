package ceui.pixiv.wearos.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.wear.compose.foundation.lazy.ScalingLazyColumn
import androidx.wear.compose.foundation.lazy.ScalingLazyListScope
import androidx.wear.compose.foundation.lazy.ScalingLazyListState
import androidx.wear.compose.foundation.lazy.items
import androidx.wear.compose.material3.ButtonColors
import androidx.wear.compose.material3.ButtonDefaults
import androidx.wear.compose.material3.Card
import androidx.wear.compose.material3.CompactButton
import androidx.wear.compose.material3.CardDefaults
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.Text
import ceui.lisa.utils.GlideUtil
import ceui.loxia.User
import ceui.pixiv.api.model.Illust
import ceui.pixiv.wearos.WatchPrefs

/**
 * 影响列表渲染的运行时开关。
 *
 * <p>真值存在 [WatchPrefs]（MMKV），这里是它的 Compose 镜像：设置页改这里，所有列表当帧刷新，
 * 不用每个卡片各自去读一次磁盘。
 */
object WatchUiFlags {
    var useLargeThumb by mutableStateOf(WatchPrefs.useLargeThumbnail)
    var hideR18 by mutableStateOf(WatchPrefs.hideR18)
    var mutedTags by mutableStateOf(WatchPrefs.mutedTags())
}

/** 带分页的作品流状态。 */
class IllustFeedState {
    var items by mutableStateOf<List<Illust>>(emptyList())
    var nextUrl by mutableStateOf<String?>(null)
    var loading by mutableStateOf(false)
    var loadingMore by mutableStateOf(false)
    var error by mutableStateOf<String?>(null)
    var finished by mutableStateOf(false)
    var loadedOnce by mutableStateOf(false)

    /** 列表真正渲染的那份（R-18 过滤只影响显示，不影响分页游标）。 */
    val visibleItems: List<Illust>
        get() {
            val muted = WatchUiFlags.mutedTags
            return items.filter { illust ->
                if (WatchUiFlags.hideR18 && illust.isR18File()) return@filter false
                if (muted.isNotEmpty()) {
                    val tags = illust.tags.orEmpty()
                    val hit = tags.any { tag ->
                        val n = tag?.name.orEmpty()
                        val tn = tag?.translated_name.orEmpty()
                        muted.any { m -> n.equals(m, ignoreCase = true) || tn.equals(m, ignoreCase = true) }
                    }
                    if (hit) return@filter false
                }
                true
            }
        }

    fun reset() {
        items = emptyList()
        nextUrl = null
        error = null
        finished = false
        loading = false
        loadingMore = false
        loadedOnce = false
    }

    /** 下拉刷新用：整页替换（`append` 是去重追加，刷新时看起来会像「什么都没发生」）。 */
    fun replace(page: List<Illust>, next: String?) {
        items = page
        nextUrl = next?.takeIf { it.isNotBlank() }
        finished = nextUrl == null
        loadedOnce = true
    }

    fun append(page: List<Illust>, next: String?) {
        items = (items + page).distinctBy { it.id }
        nextUrl = next?.takeIf { it.isNotBlank() }
        finished = nextUrl == null
        loadedOnce = true
    }
}

/** 在 `ScalingLazyColumn` 里铺开一屏作品流（含表头 / 状态 / 底部）。 */
fun ScalingLazyListScope.illustFeed(
    state: IllustFeedState,
    onOpenDetail: (Illust) -> Unit,
    header: (@Composable () -> Unit)? = null,
    footer: (@Composable () -> Unit)? = null,
) {
    if (header != null) {
        item { Box(modifier = Modifier.fillMaxWidth()) { header() } }
    }
    if (state.loading && !state.loadedOnce) {
        item { StatusText("加载中…") }
    }
    state.error?.let { message ->
        item { StatusText(message) }
    }
    if (state.loadedOnce && state.visibleItems.isEmpty() && state.error == null) {
        item { StatusText("暂无相关作品") }
    }

    items(state.visibleItems, key = { it.id }) { illust ->
        IllustCard(illust = illust, onClick = { onOpenDetail(illust) })
    }

    if (state.loadingMore) {
        item { StatusText("加载中…") }
    }
    if (footer != null) {
        item { Box(modifier = Modifier.fillMaxWidth()) { footer() } }
    }
}

/** 滚到倒数第二条时自动翻页（幂等由调用方自己 guard）。 */
@Composable
fun PagingEffect(
    listState: ScalingLazyListState,
    state: IllustFeedState,
    onLoadMore: () -> Unit,
) {
    val lastVisible by remember(listState) {
        derivedStateOf { listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1 }
    }
    LaunchedEffect(lastVisible, state.items.size, state.nextUrl) {
        if (lastVisible >= 0 && lastVisible >= state.visibleItems.size - 2) {
            onLoadMore()
        }
    }
}

/** 画师 / 用户列表条目：圆形头像 + 昵称，官方 [Card]。 */
@Composable
fun WatchUserCard(
    user: User,
    subtitle: String? = null,
    onClick: () -> Unit,
) {
    Card(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        ),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Start,
        ) {
            WatchImage(
                model = GlideUtil.getHead(user),
                modifier = Modifier
                    .size(34.dp)
                    .clip(CircleShape),
            )
            Text(
                text = user.name.orEmpty(),
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(start = 10.dp),
            )
            if (!subtitle.isNullOrBlank()) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodyExtraSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    modifier = Modifier.padding(start = 8.dp),
                )
            }
        }
    }
}

/** 空列表占位：一句话 + 一个可选动作。 */
@Composable
fun EmptyHint(text: String) {
    Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        Text(
            text = text,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** 让 `remember` 的 state 在页面间复用时不被 Compose 回收。 */
@Composable
fun rememberFeedState(): IllustFeedState = remember { IllustFeedState() }

/**
 * 在 `ScreenScaffold` 给的 padding 上再加一圈水平安全内收。
 *
 * <p>圆表在离顶/底 1/4 处的可用弦长只有屏宽的 ~0.85，卡片如果按屏宽铺满，滚到那一段就会被
 * 物理圆角切掉两侧。默认多收 18dp（≈ +36dp 总宽收窄），卡片在圆心正上方也能完整落在圆内。
 * [extraTop] 给「悬浮顶栏」留位置，避免第一张卡片压到顶栏下面。
 */
@Composable
fun watchContentPadding(
    base: PaddingValues,
    extraHorizontal: Dp = 18.dp,
    extraVertical: Dp = 4.dp,
    extraTop: Dp = 0.dp,
): PaddingValues {
    val layoutDirection = LocalLayoutDirection.current
    return PaddingValues(
        start = base.calculateStartPadding(layoutDirection) + extraHorizontal,
        end = base.calculateEndPadding(layoutDirection) + extraHorizontal,
        top = base.calculateTopPadding() + extraVertical + extraTop,
        bottom = base.calculateBottomPadding(),
    )
}

/** 选中态用亮面（`buttonColors`），未选中用暗面（`filledTonalButtonColors`）。 */
@Composable
fun selectedButtonColors(selected: Boolean): ButtonColors =
    if (selected) {
        ButtonDefaults.buttonColors()
    } else {
        ButtonDefaults.filledTonalButtonColors()
    }

/**
 * 列表顶部的返回行。
 *
 * <p>`ScreenScaffold` 的 `EdgeButton` 只在列表滚到底时才完整升起，所以二级页面在**刚进来**的
 * 那一眼是没有返回键的。顶部再放一颗始终可见的返回胶囊，避免用户找不到出口。
 */
@Composable
fun BackRow(onBack: () -> Unit, label: String = "返回") {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CompactButton(
            onClick = onBack,
            label = { Text(label) },
        )
    }
}
