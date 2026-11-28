package ceui.pixiv.wearos

import android.content.Context
import android.os.Bundle
import android.util.Log
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.WindowCompat
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import ceui.lisa.R
import ceui.lisa.activities.BaseActivity
import ceui.pixiv.api.Client
import ceui.pixiv.api.model.UserPreview
import com.google.android.material.chip.Chip
import com.google.android.material.chip.ChipGroup
import com.google.android.material.textfield.TextInputEditText
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * Wear OS 搜索页 · 100% 官方 Material 3 壳。
 *
 * <p>组件：`TextInputLayout`(FilledBox, 20dp 圆角) + `Chip`(Widget.Material3.Chip.Filter)
 * + 官方 M3 卡片列表（作品卡 / 画师卡）。
 *
 * <p>两种模式：
 * <ul>
 *   <li>**插画**：`/v1/search/illust`，`search_target=partial_match_for_tags`</li>
 *   <li>**画师**：`/v1/search/user`，命中 `user_previews`；点某位画师直接用响应里自带的作品
 *       切到作品列表，不再多发一次请求</li>
 * </ul>
 * 所有网络与 UI 写入都包 runCatching + 存活性判断；连续输入会取消上一次请求。
 */
class WatchSearchActivity : AppCompatActivity() {

    companion object {
        private const val TAG = "WatchSearch"
        private const val TARGET_ILLUST = "partial_match_for_tags"
    }

    private lateinit var input: TextInputEditText
    private lateinit var status: TextView
    private lateinit var result: RecyclerView
    private lateinit var chips: ChipGroup
    private lateinit var chipArtist: Chip

    private val illustAdapter = WatchIllustAdapter { illust ->
        runCatching { startActivity(WatchDetailActivity.intent(this, illust)) }
            .onFailure { t -> Log.w(TAG, "open detail failed", t) }
    }

    private val userAdapter = WatchUserAdapter { preview -> showArtistWorks(preview) }

    private var artistMode = false
    private var job: Job? = null

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(BaseActivity.applyWatchUiScale(newBase))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        window.decorView.setBackgroundColor(android.graphics.Color.BLACK)
        setContentView(R.layout.activity_watch_search)

        input = findViewById(R.id.search_input)
        status = findViewById(R.id.search_status)
        result = findViewById(R.id.search_result)
        chips = findViewById(R.id.search_chips)
        chipArtist = findViewById(R.id.chip_artist)

        result.layoutManager = LinearLayoutManager(this, RecyclerView.VERTICAL, false)
        result.adapter = illustAdapter
        result.clipToPadding = false
        result.isFocusable = true
        result.isFocusableInTouchMode = true

        // 切 chip = 换搜索目标：立刻把结果列表换成对应适配器，并清掉上一次的结果
        chips.setOnCheckedStateChangeListener { _, _ ->
            val nextArtistMode = chipArtist.isChecked
            if (nextArtistMode == artistMode) return@setOnCheckedStateChangeListener
            artistMode = nextArtistMode
            job?.cancel()
            illustAdapter.clear()
            userAdapter.clear()
            result.adapter = if (artistMode) userAdapter else illustAdapter
            val keyword = input.text?.toString().orEmpty().trim()
            if (keyword.isEmpty()) {
                showStatus(getString(if (artistMode) R.string.chip_artist else R.string.chip_illust))
            } else {
                search(keyword)
            }
        }

        input.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_SEARCH || actionId == EditorInfo.IME_ACTION_DONE) {
                hideKeyboard()
                search(input.text?.toString().orEmpty())
                true
            } else {
                false
            }
        }
        input.requestFocus()
    }

    private fun hideKeyboard() {
        runCatching {
            val imm = getSystemService(INPUT_METHOD_SERVICE) as? InputMethodManager
            imm?.hideSoftInputFromWindow(input.windowToken, 0)
        }
    }

    private fun search(word: String) {
        val keyword = word.trim()
        if (keyword.isEmpty()) {
            showStatus(getString(R.string.empty_list_2))
            return
        }
        job?.cancel()
        showStatus(getString(R.string.loading_text))
        job = lifecycleScope.launch {
            if (artistMode) {
                val response = runCatching { Client.appApi.searchUser(keyword) }
                if (isFinishing || isDestroyed) return@launch
                response.onSuccess { body ->
                    val users = runCatching { body.user_previews }.getOrDefault(emptyList())
                    userAdapter.submit(users)
                    if (users.isEmpty()) showStatus(getString(R.string.empty_list_2)) else hideStatus()
                }.onFailure { t ->
                    Log.w(TAG, "user search failed", t)
                    userAdapter.clear()
                    showStatus(getString(R.string.empty_list_3))
                }
            } else {
                val response = runCatching {
                    Client.appApi.searchIllustManga(
                        word = keyword,
                        sort = "date_desc",
                        search_target = TARGET_ILLUST,
                        merge_plain_keyword_results = true,
                        include_translated_tag_results = true,
                    )
                }
                if (isFinishing || isDestroyed) return@launch
                response.onSuccess { body ->
                    val items = runCatching {
                        body.illusts.distinctBy { it.id }
                    }.getOrDefault(emptyList())
                    illustAdapter.submit(items)
                    if (items.isEmpty()) showStatus(getString(R.string.empty_list_2)) else hideStatus()
                }.onFailure { t ->
                    Log.w(TAG, "illust search failed", t)
                    illustAdapter.clear()
                    showStatus(getString(R.string.empty_list_3))
                }
            }
        }
    }

    /** 点画师：用响应里自带的作品切到作品列表。 */
    private fun showArtistWorks(preview: UserPreview) {
        runCatching {
            val works = preview.illusts.distinctBy { it.id }
            if (works.isEmpty()) {
                showStatus(getString(R.string.empty_list_2))
                return
            }
            artistMode = false
            result.adapter = illustAdapter
            illustAdapter.submit(works)
            hideStatus()
            WatchToast.show(
                this,
                "${preview.user?.name.orEmpty()} · ${works.size}",
                false,
            )
        }.onFailure { t -> Log.w(TAG, "showArtistWorks failed", t) }
    }

    private fun showStatus(text: String) {
        if (isFinishing || isDestroyed) return
        runCatching {
            status.text = text
            status.visibility = View.VISIBLE
        }
    }

    private fun hideStatus() {
        if (isFinishing || isDestroyed) return
        runCatching { status.visibility = View.GONE }
    }

    override fun onDestroy() {
        job?.cancel()
        job = null
        runCatching { WatchToast.cancel() }
        super.onDestroy()
    }
}
