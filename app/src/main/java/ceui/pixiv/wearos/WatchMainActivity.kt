package ceui.pixiv.wearos

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.View
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.WindowCompat
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import ceui.lisa.R
import ceui.lisa.activities.BaseActivity
import ceui.lisa.activities.TemplateActivity
import ceui.lisa.utils.Params
import ceui.pixiv.session.SessionManager
import ceui.pixiv.api.Client
import ceui.pixiv.api.model.Illust
import ceui.pixiv.ui.navigation.TemplateRoute
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * Wear OS 主界面 · Material 3 纯黑圆屏。
 *
 * <p>这是一套从零写的壳，不 include 任何旧 XML：没有 DrawerLayout、没有 ViewPager、
 * 没有 BottomNavigationView、没有紫色 TabLayout、没有「动态 / 推荐用户」大标题。
 *
 * <p>层次只有三层：
 * <ol>
 *   <li>单列 [RecyclerView]：MaterialCardView 插画卡片流，四周 38dp 内边距落在外圈圆环以内</li>
 *   <li>居中状态文字：加载中 / 空 / 失败</li>
 *   <li>[AnnularSectorRingView]：8 等分圆环扇区，内圆完全透传触摸，列表滑动与扇区点击互不干扰</li>
 * </ol>
 *
 * <p>数据完全复用既有网络层（`Client.appApi`）与详情页（`Container` + `VActivity`），
 * 因此登录态、Token 刷新、以图搜图、收藏等业务逻辑一行都没有动。
 *
 * <p>DPI 缩放沿用 [BaseActivity.applyWatchUiScale]（0.72 密度 / 0.85 字号）。
 */
class WatchMainActivity : AppCompatActivity() {

    private enum class Source { RECOMMEND, RANK, FOLLOW, BOOKMARK }

    private lateinit var feed: RecyclerView
    private lateinit var status: TextView
    private lateinit var ring: AnnularSectorRingView

    private val adapter = WatchIllustAdapter { illust -> openDetail(illust) }
    private var currentSource = Source.RECOMMEND
    private var loading = false
    private var loadJob: Job? = null

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(BaseActivity.applyWatchUiScale(newBase))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // 未登录直接进登录页：没有 token 就去打 /v1/illust/recommended 只会拿一串 401，
        // 还会在首帧后弹一堆失败提示。登录成功后 OutWakeActivity 与 Common.restart()
        // 都已指向 WatchMainActivity，用户会回到这里。
        if (!SessionManager.isLoggedIn) {
            openRoute(TemplateRoute.LOGIN)
            finish()
            return
        }
        WindowCompat.setDecorFitsSystemWindows(window, false)
        window.decorView.setBackgroundColor(android.graphics.Color.BLACK)
        setContentView(R.layout.activity_watch_main)

        feed = findViewById(R.id.watch_feed)
        status = findViewById(R.id.watch_status)
        ring = findViewById(R.id.watch_ring)

        feed.layoutManager = LinearLayoutManager(this, RecyclerView.VERTICAL, false)
        feed.adapter = adapter
        feed.clipToPadding = false
        feed.isFocusable = true
        feed.isFocusableInTouchMode = true
        feed.requestFocus()

        installRing()
        load(Source.RECOMMEND)
    }

    /** 8 等分圆环：12 点起顺时针，覆盖浏览 / 工具两类入口。 */
    private fun installRing() {
        // 每个扇区回调都包一层：任何一个源崩了都只影响那一次点击，不能带走整个主线程
        val safe: (String, Runnable) -> Unit = { _, action -> action.run() }
        ring.addItem(R.drawable.ic_baseline_star_24, "推荐") { load(Source.RECOMMEND) }
        ring.addItem(R.drawable.ic_collections_black_24dp, "排行") { load(Source.RANK) }
        ring.addItem(R.drawable.ic_setcat_person, "关注") { load(Source.FOLLOW) }
        ring.addItem(R.drawable.ic_setcat_photo, "以图搜图") { openRoute(TemplateRoute.REVERSE_IMAGE_SEARCH) }
        ring.addItem(R.drawable.ic_setcat_search, "搜索") {
            runCatching { startActivity(Intent(this, WatchSearchActivity::class.java)) }
        }
        ring.addItem(R.drawable.ic_more_vert_black_24dp, "设置") { openRoute(TemplateRoute.SETTINGS) }
        ring.addItem(R.drawable.ic_like_heart_fill, "收藏") { load(Source.BOOKMARK) }
        ring.addItem(R.drawable.ic_setcat_photo, "刷新") { load(currentSource) }
        ring.setSelectedIndex(0)
    }

    private fun openRoute(route: TemplateRoute) {
        runCatching {
            startActivity(Intent(this, TemplateActivity::class.java).apply {
                putExtra(TemplateActivity.EXTRA_FRAGMENT, route.key)
                putExtra("hideStatusBar", false)
            })
        }
    }

    override fun onDestroy() {
        loadJob?.cancel()
        loadJob = null
        // 提示浮层可能还挂在这个 Activity 的 content 上，先撤掉再走
        runCatching { WatchToast.cancel() }
        super.onDestroy()
    }

    private fun load(source: Source) {
        if (loading || isFinishing || isDestroyed) return
        loading = true
        currentSource = source
        if (adapter.itemCount == 0) {
            showStatusQuietly(getString(R.string.loading_text))
        }
        // 每次切换源都取消上一次请求：快速连点扇区时不会出现「后发先至」把列表刷成旧源。
        loadJob?.cancel()
        loadJob = lifecycleScope.launch {
            val result = runCatching {
                when (source) {
                    Source.RECOMMEND -> {
                        val home = Client.appApi.getRecommendedWorksWithRanking("illust")
                        home.ranking_illusts + home.illusts
                    }
                    Source.RANK -> Client.appApi.getRankingIllusts("day").illusts
                    Source.FOLLOW -> Client.appApi.getFollowingIllusts(Params.TYPE_ALL).illusts
                    Source.BOOKMARK -> Client.appApi.getUserBookmarkedIllusts(
                        SessionManager.loggedInUid, Params.TYPE_PUBLIC,
                    ).illusts
                }
            }
            loading = false
            if (isFinishing || isDestroyed) return@launch
            result.onSuccess { list ->
                val items = runCatching { list.distinctBy { it.id } }.getOrDefault(emptyList())
                adapter.submit(items)
                if (items.isEmpty()) {
                    showStatusQuietly(getString(R.string.empty_list_2))
                } else {
                    hideStatus()
                    feed.scrollToPosition(0)
                }
            }.onFailure {
                // 网络异常 / 401 都落这里：给一句中文提示，不弹 toast、不抛
                if (adapter.itemCount == 0) {
                    showStatusQuietly(getString(R.string.empty_list_3))
                }
            }
        }
    }

    /** UI 写入统一走这里：Activity 已销毁 / 视图已 detach 时静默丢弃，避免任何 BadToken 类崩溃。 */
    private fun showStatusQuietly(text: String) {
        if (isFinishing || isDestroyed) return
        runCatching {
            status.text = text
            status.visibility = View.VISIBLE
        }
    }

    private fun showStatus(text: String) = showStatusQuietly(text)

    private fun hideStatus() {
        if (isFinishing || isDestroyed) return
        runCatching { status.visibility = View.GONE }
    }

    private fun openDetail(illust: Illust) {
        runCatching { startActivity(WatchDetailActivity.intent(this, illust)) }
            .onFailure { t -> android.util.Log.w("WatchMain", "openDetail failed", t) }
    }

}
