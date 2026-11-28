package ceui.pixiv.wearos

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.WindowCompat
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import ceui.lisa.R
import ceui.lisa.activities.BaseActivity
import ceui.lisa.activities.SearchActivity
import ceui.lisa.activities.TemplateActivity
import ceui.lisa.activities.VActivity
import ceui.lisa.core.Container
import ceui.lisa.core.PageData
import ceui.lisa.utils.GlideUtil
import ceui.lisa.utils.Params
import ceui.pixiv.session.SessionManager
import ceui.pixiv.api.Client
import ceui.pixiv.api.model.Illust
import ceui.pixiv.ui.navigation.TemplateRoute
import com.bumptech.glide.Glide
import kotlinx.coroutines.launch
import java.util.UUID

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

    private enum class Source { RECOMMEND, RANK, FOLLOW }

    private lateinit var feed: RecyclerView
    private lateinit var status: TextView
    private lateinit var ring: AnnularSectorRingView

    private val adapter = IllustCardAdapter()
    private var currentSource = Source.RECOMMEND
    private var loading = false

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
        ring.addItem(R.drawable.ic_baseline_star_24, "推荐") { load(Source.RECOMMEND) }
        ring.addItem(R.drawable.ic_collections_black_24dp, "排行") { load(Source.RANK) }
        ring.addItem(R.drawable.ic_setcat_person, "关注") { load(Source.FOLLOW) }
        ring.addItem(R.drawable.ic_setcat_photo, "以图搜图") { openRoute(TemplateRoute.REVERSE_IMAGE_SEARCH) }
        ring.addItem(R.drawable.ic_setcat_search, "搜索") {
            startActivity(Intent(this, SearchActivity::class.java))
        }
        ring.addItem(R.drawable.ic_more_vert_black_24dp, "设置") { openRoute(TemplateRoute.SETTINGS) }
        ring.addItem(R.drawable.ic_like_heart_fill, "收藏") { openRoute(TemplateRoute.ILLUST_BOOKMARKS) }
        ring.addItem(R.drawable.ic_setcat_photo, "刷新") { load(currentSource) }
        ring.setSelectedIndex(0)
    }

    private fun openRoute(route: TemplateRoute) {
        startActivity(Intent(this, TemplateActivity::class.java).apply {
            putExtra(TemplateActivity.EXTRA_FRAGMENT, route.key)
            putExtra("hideStatusBar", false)
        })
    }

    private fun load(source: Source) {
        if (loading) return
        loading = true
        currentSource = source
        if (adapter.itemCount == 0) {
            showStatus(getString(R.string.loading_text))
        }
        lifecycleScope.launch {
            val result = runCatching {
                when (source) {
                    Source.RECOMMEND -> {
                        val home = Client.appApi.getRecommendedWorksWithRanking("illust")
                        home.ranking_illusts + home.illusts
                    }
                    Source.RANK -> Client.appApi.getRankingIllusts("day").illusts
                    Source.FOLLOW -> Client.appApi.getFollowingIllusts(Params.TYPE_ALL).illusts
                }
            }
            loading = false
            result.onSuccess { list ->
                val items = list.distinctBy { it.id }
                adapter.submit(items)
                if (items.isEmpty()) {
                    showStatus(getString(R.string.empty_list_2))
                } else {
                    hideStatus()
                    feed.scrollToPosition(0)
                }
            }.onFailure {
                if (adapter.itemCount == 0) {
                    showStatus(getString(R.string.empty_list_3))
                }
            }
        }
    }

    private fun showStatus(text: String) {
        status.text = text
        status.visibility = View.VISIBLE
    }

    private fun hideStatus() {
        status.visibility = View.GONE
    }

    private fun openDetail(illust: Illust) {
        val sessionUuid = UUID.randomUUID().toString()
        val list = adapter.items()
        val position = list.indexOfFirst { it.id == illust.id }.coerceAtLeast(0)
        Container.get().addPageToMap(PageData(sessionUuid, null, list))
        startActivity(Intent(this, VActivity::class.java).apply {
            putExtra(Params.POSITION, position)
            putExtra(Params.PAGE_UUID, sessionUuid)
        })
    }

    // ── 适配器 ────────────────────────────────────────────────────────────

    private inner class IllustCardAdapter : RecyclerView.Adapter<IllustCardAdapter.Holder>() {

        private val data = ArrayList<Illust>()

        fun items(): List<Illust> = ArrayList(data)

        fun submit(list: List<Illust>) {
            data.clear()
            data.addAll(list)
            notifyDataSetChanged()
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
            val view = LayoutInflater.from(parent.context)
                .inflate(R.layout.cell_watch_illust, parent, false)
            return Holder(view)
        }

        override fun getItemCount(): Int = data.size

        override fun onBindViewHolder(holder: Holder, position: Int) {
            holder.bind(data[position])
        }

        inner class Holder(itemView: View) : RecyclerView.ViewHolder(itemView) {
            private val image: ImageView = itemView.findViewById(R.id.card_image)
            private val title: TextView = itemView.findViewById(R.id.card_title)

            fun bind(illust: Illust) {
                title.text = illust.title.orEmpty()
                Glide.with(image)
                    .load(GlideUtil.getMediumImg(illust))
                    .centerCrop()
                    .into(image)
                itemView.setOnClickListener { openDetail(illust) }
            }
        }
    }
}
