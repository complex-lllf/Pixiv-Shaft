package ceui.pixiv.wearos

import android.content.Context
import android.os.Bundle
import android.util.Log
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
import com.google.android.material.chip.Chip
import com.google.android.material.textfield.TextInputEditText
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * Wear OS 搜索页 · 100% 官方 Material 3 壳。
 *
 * <p>组件全部来自 official material：`TextInputLayout`(FilledBox + 20dp 圆角)、
 * `Chip`(Widget.Material3.Chip.Filter)、`RecyclerView`(官方 M3 卡片)。
 * 旧的 SearchActivity（TabLayout + 小说 tab + 紫色顶栏）不再被任何入口拉起。
 *
 * <p>稳定性：所有网络与 UI 写入都包 runCatching + 存活性判断，
 * 输入为空不发请求，连续输入会取消上一次请求（避免后发先至）。
 */
class WatchSearchActivity : AppCompatActivity() {

    companion object {
        private const val TAG = "WatchSearch"
        private const val TARGET_ILLUST = "partial_match_for_tags"
        private const val TARGET_ARTIST = "exact_match_for_tags"
    }

    private lateinit var input: TextInputEditText
    private lateinit var status: TextView
    private lateinit var result: RecyclerView
    private lateinit var chipIllust: Chip

    private val adapter = WatchIllustAdapter { illust ->
        runCatching { startActivity(WatchDetailActivity.intent(this, illust)) }
            .onFailure { t -> Log.w(TAG, "open detail failed", t) }
    }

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
        chipIllust = findViewById(R.id.chip_illust)

        result.layoutManager = LinearLayoutManager(this, RecyclerView.VERTICAL, false)
        result.adapter = adapter
        result.clipToPadding = false
        result.isFocusable = true
        result.isFocusableInTouchMode = true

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
            val target = if (chipIllust.isChecked) TARGET_ILLUST else TARGET_ARTIST
            val response = runCatching {
                Client.appApi.searchIllustManga(
                    word = keyword,
                    sort = "date_desc",
                    search_target = target,
                    merge_plain_keyword_results = true,
                    include_translated_tag_results = true,
                )
            }
            if (isFinishing || isDestroyed) return@launch
            response.onSuccess { body ->
                val items = runCatching {
                    body.illusts.distinctBy { it.id }
                }.getOrDefault(emptyList())
                adapter.submit(items)
                if (items.isEmpty()) {
                    showStatus(getString(R.string.empty_list_2))
                } else {
                    hideStatus()
                }
            }.onFailure { t ->
                Log.w(TAG, "search failed", t)
                adapter.clear()
                showStatus(getString(R.string.empty_list_3))
            }
        }
    }

    private fun showStatus(text: String) {
        if (isFinishing || isDestroyed) return
        runCatching {
            status.text = text
            status.visibility = android.view.View.VISIBLE
        }
    }

    private fun hideStatus() {
        if (isFinishing || isDestroyed) return
        runCatching { status.visibility = android.view.View.GONE }
    }

    override fun onDestroy() {
        job?.cancel()
        job = null
        runCatching { WatchToast.cancel() }
        super.onDestroy()
    }
}
