package ceui.pixiv.wearos

import android.content.Context
import android.net.Uri
import android.os.Bundle
import android.util.Log
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.WindowCompat
import ceui.lisa.R
import ceui.lisa.activities.BaseActivity
import ceui.lisa.utils.ReverseImage
import com.google.android.material.chip.Chip

/**
 * 以图搜图 · 官方 Material 3 壳。
 *
 * <p>流程：本页选引擎（SauceNao / ascii2d）→ 系统图片选择器取图 →
 * 交给既有的 [ReverseImage.search]（它负责把图片塞进 WebView、按引擎的上传页发起搜索）。
 *
 * <p>踩过的坑：旧版直接从圆环扇区 `startActivity(TemplateActivity + REVERSE_IMAGE_SEARCH)`，
 * 但那条路由需要 `Params.URL` 与 `Params.REVERSE_SEARCH_IMAGE_URI` 两个 extra，
 * 少一个 WebView 就是白屏 —— 点了像没反应。现在改成先选图再调，链路才完整。
 */
class WatchReverseActivity : AppCompatActivity() {

    companion object {
        private const val TAG = "WatchReverse"
    }

    private lateinit var chipSauceNao: Chip
    private lateinit var chipAscii2d: Chip

    /** 系统图片选择器：拿到 Uri 立刻发起搜索。 */
    private val pickImage = registerForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri == null) return@registerForActivityResult
        startSearch(uri)
    }

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(BaseActivity.applyWatchUiScale(newBase))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        window.decorView.setBackgroundColor(android.graphics.Color.BLACK)
        setContentView(R.layout.activity_watch_reverse)

        chipSauceNao = findViewById(R.id.chip_saucenao)
        chipAscii2d = findViewById(R.id.chip_ascii2d)

        findViewById<android.view.View>(R.id.reverse_pick).setOnClickListener {
            runCatching {
                pickImage.launch("image/*")
            }.onFailure { t ->
                Log.w(TAG, "picker failed", t)
                WatchToast.show(this, getString(R.string.watch_reverse_pick_failed), false)
            }
        }
    }

    private fun startSearch(uri: Uri) {
        try {
            if (!ReverseImage.isFileSizeOkToSearch(uri)) {
                WatchToast.show(this, getString(R.string.watch_reverse_too_large), true)
                return
            }
            val provider = if (chipAscii2d.isChecked) {
                ReverseImage.ReverseProvider.Ascii2D
            } else {
                ReverseImage.DEFAULT_ENGINE
            }
            ReverseImage.search(this, uri, provider)
        } catch (t: Throwable) {
            Log.w(TAG, "search failed", t)
            WatchToast.show(this, getString(R.string.watch_reverse_pick_failed), true)
        }
    }

    override fun onDestroy() {
        runCatching { WatchToast.cancel() }
        super.onDestroy()
    }
}
