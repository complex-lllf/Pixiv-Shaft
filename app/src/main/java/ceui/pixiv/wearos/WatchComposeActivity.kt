package ceui.pixiv.wearos

import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.lifecycleScope
import androidx.wear.compose.foundation.lazy.TransformingLazyColumn
import androidx.wear.compose.foundation.lazy.rememberTransformingLazyColumnState
import androidx.wear.compose.material3.AppScaffold
import androidx.wear.compose.material3.Button
import androidx.wear.compose.material3.ButtonDefaults
import androidx.wear.compose.material3.Card
import androidx.wear.compose.material3.CardDefaults
import androidx.wear.compose.material3.FilterChip
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.ScreenScaffold
import androidx.wear.compose.material3.Text
import ceui.lisa.activities.BaseActivity
import ceui.lisa.utils.GlideUtil
import ceui.pixiv.api.Client
import ceui.pixiv.api.model.Illust
import ceui.pixiv.session.SessionManager
import coil.compose.AsyncImage
import coil.request.ImageRequest
import kotlinx.coroutines.launch

/**
 * Wear OS 主界面 · Jetpack Compose for Wear OS Material 3。
 *
 * <p>100% 官方组件：`AppScaffold` + `ScreenScaffold` + `TransformingLazyColumn`
 * （滚动到上下圆弧自动弧形缩放淡出，原生支持旋转表冠/表圈）+ `Card` + `FilterChip` + `Button`。
 * 没有自绘 Canvas 弧线、没有手写圆角背景。
 *
 * <p>数据仍然走既有 `Client.appApi`（登录态 / Token 刷新 / 代理全部沿用），
 * 未登录直接跳登录页，避免无 token 打 401。
 */
class WatchComposeActivity : ComponentActivity() {

    private enum class Source(val label: String) {
        RECOMMEND("推荐"),
        RANK("排行"),
        FOLLOW("关注"),
        BOOKMARK("收藏"),
    }

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(BaseActivity.applyWatchUiScale(newBase))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (!SessionManager.isLoggedIn) {
            startActivity(Intent(this, ceui.lisa.activities.TemplateActivity::class.java).apply {
                putExtra(ceui.lisa.activities.TemplateActivity.EXTRA_FRAGMENT,
                    ceui.pixiv.ui.navigation.TemplateRoute.LOGIN.key)
            })
            finish()
            return
        }
        setContent { WearHomeScreen() }
    }

    @Composable
    private fun WearHomeScreen() {
        val items = remember { mutableStateListOf<Illust>() }
        var source by remember { mutableStateOf(Source.RECOMMEND) }
        var status by remember { mutableStateOf("") }
        val listState = rememberTransformingLazyColumnState()

        // 首次加载 + 切换来源
        androidx.compose.runtime.LaunchedEffect(source) {
            status = "加载中…"
            val result = runCatching { fetch(source) }
            result.onSuccess { list ->
                items.clear()
                items.addAll(list)
                status = if (list.isEmpty()) "这里什么都没有" else ""
            }.onFailure { t ->
                status = "网络不可用：" + (t.message ?: t.javaClass.simpleName)
            }
        }

        AppScaffold {
            ScreenScaffold(scrollState = listState) {
                TransformingLazyColumn(
                    state = listState,
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
                    modifier = Modifier.fillMaxSize().background(Color.Black),
                ) {
                    item {
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            androidx.compose.foundation.layout.Row(
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Source.entries.forEach { candidate ->
                                    FilterChip(
                                        selected = candidate == source,
                                        onClick = { source = candidate },
                                        label = { Text(candidate.label) },
                                    )
                                }
                            }
                            if (status.isNotEmpty()) {
                                Text(
                                    text = status,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(top = 6.dp),
                                )
                            }
                        }
                    }
                    items(items.size) { index ->
                        val illust = items[index]
                        val context = this@WatchComposeActivity
                        Card(
                            onClick = {
                                startActivity(WatchDetailActivity.intent(context, illust))
                            },
                            modifier = Modifier.fillMaxWidth(),
                            colors = CardDefaults.cardColors(
                                containerColor = MaterialTheme.colorScheme.surfaceContainer,
                            ),
                        ) {
                            Column {
                                AsyncImage(
                                    model = ImageRequest.Builder(context)
                                        .data(GlideUtil.getMediumImg(illust).toString())
                                        .crossfade(true)
                                        .build(),
                                    contentDescription = illust.title,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxWidth().height(120.dp),
                                )
                                Text(
                                    text = illust.title.orEmpty(),
                                    style = MaterialTheme.typography.titleSmall,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                )
                            }
                        }
                    }
                    if (items.isEmpty() && status.isEmpty()) {
                        item {
                            Text(
                                text = "…",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    // 底部贴弧主操作：搜索（官方 Button，天然圆角大胶囊）
                    item {
                        Box(
                            modifier = Modifier.fillMaxWidth(),
                            contentAlignment = Alignment.Center,
                        ) {
                            Button(
                                onClick = {
                                    startActivity(
                                        Intent(this@WatchComposeActivity, WatchSearchActivity::class.java)
                                    )
                                },
                                colors = ButtonDefaults.filledTonalButtonColors(),
                            ) {
                                Text("搜索")
                            }
                        }
                    }
                }
            }
        }
    }

    private suspend fun fetch(source: Source): List<Illust> = when (source) {
        Source.RECOMMEND -> {
            val home = Client.appApi.getRecommendedWorksWithRanking("illust")
            (home.ranking_illusts + home.illusts).distinctBy { it.id }
        }
        Source.RANK -> Client.appApi.getRankingIllusts("day").illusts.distinctBy { it.id }
        Source.FOLLOW -> Client.appApi.getFollowingIllusts(
            ceui.lisa.utils.Params.TYPE_ALL,
        ).illusts.distinctBy { it.id }
        Source.BOOKMARK -> Client.appApi.getUserBookmarkedIllusts(
            SessionManager.loggedInUid,
            ceui.lisa.utils.Params.TYPE_PUBLIC,
        ).illusts.distinctBy { it.id }
    }
}
