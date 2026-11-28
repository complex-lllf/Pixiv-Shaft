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

    /**
     * 外圈扇区：5 等分，只放**互不重复**的入口。
     *
     * <p>去掉的两个：以图搜图（需要先选图才有意义，放在环上和搜索重复）、
     * 刷新（和「推荐」完全同源，等于同一份数据按两次）。
     *
     * <p>每次点击都立刻给反馈：Toast 报出动作名 + 顶部来源标签同步更新。
     * 手表上没有 hover，列表又可能停在同一份数据上，静默执行会被当成「点不了」。
     */
    private fun installRing() {
        ring.addItem(R.drawable.ic_home_black_24dp, "推荐") {
            WatchToast.show(this, "推荐", false)
            load(Source.RECOMMEND)
        }
        ring.addItem(R.drawable.ic_equalizer_black_24dp, "排行") {
            WatchToast.show(this, "今日排行", false)
            load(Source.RANK)
        }
        ring.addItem(R.drawable.ic_baseline_explore_24, "关注") {
            WatchToast.show(this, "关注", false)
            load(Source.FOLLOW)
        }
        ring.addItem(R.drawable.ic_favorite_black_24dp, "收藏") {
            WatchToast.show(this, "我的收藏", false)
            load(Source.BOOKMARK)
        }
        ring.addItem(R.drawable.ic_search_black_24dp, "搜索") {
            WatchToast.show(this, "搜索", false)
            launch(WatchSearchActivity::class.java)
        }
        ring.setSelectedIndex(0)
        updateSourceLabel("推荐")
    }

    /** 顶部来源标签：让「当前在看什么」一眼可见，也是每次切换扇区的即时反馈。 */
    private fun updateSourceLabel(name: String) {
        if (isFinishing || isDestroyed) return
        runCatching { findViewById<TextView>(R.id.watch_source)?.text = name }
    }

    private fun launch(cls: Class<*>) {
        runCatching { startActivity(Intent(this, cls)) }
            .onFailure { t -> android.util.Log.w("WatchMain", "launch failed", t) }
    }

    private fun openRoute(route: TemplateRoute) {
        runCatching {
            startActivity(Intent(this, TemplateActivity::class.java).apply {
                putExtra(TemplateActivity.EXTRA_FRAGMENT, route.key)
                putExtra("hideStatusBar", false)
            })
        }
    }

    override fun onResume() {
        super.onResume()
        // 从详情页回来时把来源标签补回来（页面可能被系统回收重建过）
        updateSourceLabel(
            when (currentSource) {
                Source.RECOMMEND -> "推荐"
                Source.RANK -> "今日排行"
                Source.FOLLOW -> "关注"
                Source.BOOKMARK -> "我的收藏"
            },
        )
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
        updateSourceLabel(
            when (source) {
                Source.RECOMMEND -> "推荐"
                Source.RANK -> "今日排行"
                Source.FOLLOW -> "关注"
                Source.BOOKMARK -> "我的收藏"
            },
        )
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
                    android.util.Log.w("WatchNet", "load " + source + " returned empty")
                    showStatusQuietly(getString(R.string.empty_list_2) + " (" + source + ")")
                } else {
                    hideStatus()
                    feed.scrollToPosition(0)
                }
            }.onFailure { t ->
                // 网络异常 / 401 都落这里：把真实原因打到日志与屏幕，别再静默成「明明没数据」
                android.util.Log.w("WatchNet", "load " + source + " failed", t)
                if (adapter.itemCount == 0) {
                    showStatusQuietly(getString(R.string.empty_list_3) + "
" + describe(t))
                }
            }
        }
    }

    /** UI 写入统一走这里：Activity 已销毁 / 视图已 detach 时静默丢弃，避免任何 BadToken 类崩溃。 */

    /** 把异常压成一行人话：401 / 超时 / 解析错一眼能看出来。 */
    private fun describe(t: Throwable): String {
        val chain = generateSequence(t) { it.cause }.take(3).joinToString(" <- ") { e ->
            e.javaClass.simpleName + ": " + (e.message ?: "")
        }
        return chain.take(160)
    }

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
