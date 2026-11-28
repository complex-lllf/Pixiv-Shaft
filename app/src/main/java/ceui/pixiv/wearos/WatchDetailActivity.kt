package ceui.pixiv.wearos

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.graphics.Matrix
import android.graphics.drawable.Drawable
import android.os.Bundle
import android.util.Log
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.WindowCompat
import ceui.lisa.R
import ceui.lisa.activities.BaseActivity
import ceui.lisa.utils.GlideUtil
import ceui.lisa.utils.Params
import ceui.lisa.utils.PixivOperate
import ceui.pixiv.api.model.Illust
import com.bumptech.glide.Glide
import com.bumptech.glide.request.target.CustomTarget
import com.bumptech.glide.request.transition.Transition
import com.google.android.material.button.MaterialButton
import com.google.android.material.chip.Chip
import com.google.android.material.chip.ChipGroup

/**
 * Wear OS 作品详情 · 100% 官方 Material 3 壳。
 *
 * <p>不再复用旧的 V3 详情页（BottomSheet / 悬浮胶囊 / 顶栏分享按钮那套一律不出现）：
 * 全屏图 + 底部一列官方 M3 组件（标题 / 画师 / Chip 标签 / MaterialButton 组）。
 *
 * <p>缩放与拖动自己用 [Matrix] + [ScaleGestureDetector] 实现，不引第三方缩放控件，
 * 避免控件版本差异导致的膨胀失败；所有交互都包在 try/catch 里，图片没加载好时按钮只提示不崩。
 */
class WatchDetailActivity : AppCompatActivity() {

    companion object {
        private const val TAG = "WatchDetail"
        private const val EXTRA_ILLUST = "watch_illust"

        /** 打开详情页：直接塞 Serializable 的 Illust，不经过旧的 Container/VActivity 体系。 */
        @JvmStatic
        fun intent(context: Context, illust: Illust): Intent =
            Intent(context, WatchDetailActivity::class.java)
                .putExtra(EXTRA_ILLUST, illust)
    }

    private lateinit var image: ImageView
    private lateinit var title: TextView
    private lateinit var artist: TextView
    private lateinit var tags: ChipGroup
    private lateinit var likeButton: MaterialButton
    private lateinit var followButton: MaterialButton

    private val imageMatrix = Matrix()
    private var baseMatrix = Matrix()
    private var scaleFactor = 1f
    private var lastX = 0f
    private var lastY = 0f

    private lateinit var scaleDetector: ScaleGestureDetector
    private lateinit var gestureDetector: GestureDetector

    private var illust: Illust? = null

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(BaseActivity.applyWatchUiScale(newBase))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        window.decorView.setBackgroundColor(android.graphics.Color.BLACK)
        setContentView(R.layout.activity_watch_detail)

        val bean = intent?.getSerializableExtra(EXTRA_ILLUST) as? Illust
        if (bean == null) {
            finish()
            return
        }
        illust = bean

        image = findViewById(R.id.detail_image)
        title = findViewById(R.id.detail_title)
        artist = findViewById(R.id.detail_artist)
        tags = findViewById(R.id.detail_tags)
        likeButton = findViewById(R.id.detail_like)
        followButton = findViewById(R.id.detail_follow)

        title.text = bean.title.orEmpty()
        artist.text = bean.user?.name.orEmpty()
        bindTags(bean)
        bindButtons(bean)
        bindImage(bean)
        installZoom()
    }

    // ── 图片 ────────────────────────────────────────────────────────────

    private fun bindImage(bean: Illust) {
        Glide.with(this)
            .load(GlideUtil.getLargeImage(bean, 0))
            .into(object : CustomTarget<Drawable>() {
                override fun onResourceReady(resource: Drawable, transition: Transition<in Drawable>?) {
                    if (isFinishing || isDestroyed) return
                    image.setImageDrawable(resource)
                    fitImage()
                }

                override fun onLoadCleared(placeholder: Drawable?) {
                    image.setImageDrawable(null)
                }
            })
    }

    /** 等比缩放到「整图可见」，之后所有交互都在这个基准矩阵上叠。 */
    private fun fitImage() {
        val drawable = image.drawable ?: return
        val vw = image.width.toFloat()
        val vh = image.height.toFloat()
        if (vw <= 0f || vh <= 0f) {
            image.post { fitImage() }
            return
        }
        val dw = drawable.intrinsicWidth.toFloat()
        val dh = drawable.intrinsicHeight.toFloat()
        if (dw <= 0f || dh <= 0f) return
        val scale = minOf(vw / dw, vh / dh)
        val dx = (vw - dw * scale) / 2f
        val dy = (vh - dh * scale) / 2f
        baseMatrix = Matrix().apply {
            postScale(scale, scale)
            postTranslate(dx, dy)
        }
        imageMatrix.set(baseMatrix)
        image.imageMatrix = imageMatrix
        scaleFactor = 1f
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun installZoom() {
        scaleDetector = ScaleGestureDetector(this, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
            override fun onScale(detector: ScaleGestureDetector): Boolean {
                val target = (scaleFactor * detector.scaleFactor).coerceIn(1f, 6f)
                val factor = target / scaleFactor
                scaleFactor = target
                imageMatrix.postScale(
                    factor, factor,
                    detector.focusX.coerceIn(0f, image.width.toFloat()),
                    detector.focusY.coerceIn(0f, image.height.toFloat()),
                )
                image.imageMatrix = imageMatrix
                return true
            }
        })
        gestureDetector = GestureDetector(this, object : GestureDetector.SimpleOnGestureListener() {
            override fun onDown(e: MotionEvent): Boolean = true
        })
        image.setOnTouchListener { _, event ->
            try {
                scaleDetector.onTouchEvent(event)
                gestureDetector.onTouchEvent(event)
                when (event.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        lastX = event.x
                        lastY = event.y
                    }
                    MotionEvent.ACTION_MOVE -> {
                        if (!scaleDetector.isInProgress && scaleFactor > 1f) {
                            val dx = event.x - lastX
                            val dy = event.y - lastY
                            lastX = event.x
                            lastY = event.y
                            imageMatrix.postTranslate(dx, dy)
                            image.imageMatrix = imageMatrix
                        }
                    }
                    MotionEvent.ACTION_UP -> {
                        // 轻点图片 = 退出详情（手表上最顺手的返回方式）
                        if (scaleFactor <= 1.02f) {
                            onBackPressedDispatcher.onBackPressed()
                        }
                    }
                }
            } catch (t: Throwable) {
                Log.w(TAG, "zoom failed", t)
            }
            true
        }
    }

    // ── 数据绑定 ────────────────────────────────────────────────────────

    private fun bindTags(bean: Illust) {
        tags.removeAllViews()
        val names = bean.tags?.mapNotNull { it?.name }?.take(4).orEmpty()
        names.forEach { name ->
            val chip = Chip(this).apply {
                text = name
                isClickable = false
                setEnsureMinTouchTargetSize(false)
            }
            tags.addView(chip)
        }
        tags.visibility = if (names.isEmpty()) View.GONE else View.VISIBLE
    }

    private fun bindButtons(bean: Illust) {
        val followed = bean.user?.is_followed == true
        followButton.text = getString(if (followed) R.string.post_unfollow else R.string.follow)
        followButton.setOnClickListener {
            val user = bean.user ?: return@setOnClickListener
            runCatching {
                if (bean.user?.is_followed == true) {
                    PixivOperate.postUnFollowUser(user.id)
                } else {
                    PixivOperate.postFollowUser(user.id, Params.TYPE_PUBLIC)
                }
                WatchToast.show(this, getString(R.string.post_follow), false)
            }.onFailure { t -> Log.w(TAG, "follow failed", t) }
        }

        likeButton.setOnClickListener {
            runCatching {
                PixivOperate.postLikeDefaultStarType(bean)
                WatchToast.show(this, getString(R.string.bookmark), false)
            }.onFailure { t -> Log.w(TAG, "like failed", t) }
        }

        findViewById<View>(R.id.detail_back).setOnClickListener {
            onBackPressedDispatcher.onBackPressed()
        }
    }
}
