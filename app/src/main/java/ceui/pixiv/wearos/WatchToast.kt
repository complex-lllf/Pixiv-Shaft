package ceui.pixiv.wearos

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.graphics.Color
import android.os.Handler
import com.google.android.material.color.MaterialColors
import android.os.Looper
import android.util.Log
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.TextView

/**
 * Wear OS 提示浮层（替代 `android.widget.Toast` 与 `com.hjq.toast.Toaster`）。
 *
 * <h3>为什么必须自己画</h3>
 * 三星 Wear OS 上 `Toast.show()` 会抛
 * {@code java.lang.RuntimeException: setView must have been called}：
 * 系统的 Wear Toast 走的是通知式样式，`Toast.makeText()` 造出来的实例没有 view，
 * 一 show 就崩。第三方库 Toaster 是把 `Toast.show()` 丢到自己的 Handler 里延迟执行，
 * 崩在没栈的回调里（`xh.k.run`），外面 try/catch 根本拦不住。
 *
 * <h3>做法</h3>
 * 直接往当前 Activity 的 `android.R.id.content` 上叠一个圆角 TextView，淡入 → 停留 → 淡出 → 移除。
 * 全程不碰 `android.widget.Toast`，也不依赖任何第三方 toast 库。
 *
 * <h3>线程</h3>
 * 任意线程可调；非主线程自动 post 到主线程。找不到前台 Activity 时只记日志，
 * 绝不让「提示」把进程带崩。
 */
object WatchToast {

    private const val TAG = "WatchToast"
    private const val SHORT_MS = 1_600L
    private const val LONG_MS = 2_800L
    private const val DIMEN_DP = 14f

    private val mainHandler = Handler(Looper.getMainLooper())

    private var currentView: View? = null
    private var currentHost: ViewGroup? = null
    private var hideTask: Runnable? = null

    /** 显示一条提示。 */
    @JvmStatic
    @JvmOverloads
    fun show(context: Context?, text: CharSequence?, isLong: Boolean = false) {
        if (text.isNullOrEmpty()) return
        if (Looper.myLooper() != Looper.getMainLooper()) {
            mainHandler.post { show(context, text, isLong) }
            return
        }
        try {
            val activity = findActivity(context)
            val host = activity?.findViewById<ViewGroup>(android.R.id.content)
            if (activity == null || host == null) {
                Log.d(TAG, "no foreground activity, drop toast: $text")
                return
            }
            dismissNow()
            val label = buildLabel(activity, text)
            val lp = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL,
            ).apply {
                bottomMargin = (48 * activity.resources.displayMetrics.density).toInt()
                leftMargin = (24 * activity.resources.displayMetrics.density).toInt()
                rightMargin = (24 * activity.resources.displayMetrics.density).toInt()
            }
            host.addView(label, lp)
            currentView = label
            currentHost = host
            label.alpha = 0f
            label.animate().alpha(1f).setDuration(120L).start()

            val task = Runnable { dismissNow() }
            hideTask = task
            label.postDelayed(task, if (isLong) LONG_MS else SHORT_MS)
        } catch (t: Throwable) {
            // 提示永远不该比业务重要
            Log.w(TAG, "show failed", t)
        }
    }

    /** 立即撤掉当前提示（关页面、切页时调用）。 */
    @JvmStatic
    fun cancel() {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            mainHandler.post { dismissNow() }
        } else {
            dismissNow()
        }
    }

    private fun dismissNow() {
        hideTask?.let { task -> currentView?.removeCallbacks(task) }
        hideTask = null
        val view = currentView
        val host = currentHost
        currentView = null
        currentHost = null
        if (view == null) return
        try {
            view.animate().cancel()
            view.animate().alpha(0f).setDuration(160L).withEndAction {
                runCatching { host?.removeView(view) }
            }.start()
        } catch (t: Throwable) {
            runCatching { host?.removeView(view) }
        }
    }

    /**
     * 提示卡片：优先用官方 `MaterialCardView`（M3 填充卡：colorSurfaceContainerHigh 底、
     * colorOutlineVariant 描边、官方圆角与水波纹容器语义）；宿主主题不是 Material 时
     * （旧页面仍是 AppCompat 主题）退回一个纯色背景的 TextView —— 两种分支都**不用自绘
     * GradientDrawable**。
     */
    private fun buildLabel(activity: Activity, text: CharSequence): View {
        val density = activity.resources.displayMetrics.density
        val padH = (DIMEN_DP * density).toInt()
        val padV = (8 * density).toInt()

        val label = TextView(activity).apply {
            this.text = text
            setTextColor(MaterialColors.getColor(
                this,
                com.google.android.material.R.attr.colorOnSurface,
                Color.WHITE,
            ))
            textSize = 11f
            gravity = Gravity.CENTER
            maxLines = 3
            setPadding(padH, padV, padH, padV)
        }

        return runCatching {
            val card = com.google.android.material.card.MaterialCardView(activity).apply {
                radius = 20 * density
                setCardBackgroundColor(MaterialColors.getColor(
                    this,
                    com.google.android.material.R.attr.colorSurfaceContainerHigh,
                    0xFF1E1F22.toInt(),
                ))
                strokeColor = MaterialColors.getColor(
                    this,
                    com.google.android.material.R.attr.colorOutlineVariant,
                    0x33FFFFFF,
                )
                strokeWidth = (1 * density).toInt()
                cardElevation = 3 * density
                addView(label)
            }
            card
        }.getOrElse {
            // 非 Material 主题的宿主：纯色底，不要圆角自绘
            label.setBackgroundColor(MaterialColors.getColor(
                label,
                com.google.android.material.R.attr.colorSurfaceContainerHigh,
                0xFF1E1F22.toInt(),
            ))
            label
        }
    }

    /** 若给的是 Activity 直接用；否则沿 ContextWrapper 往上找；最后退到全局 currentActivity。 */
    private fun findActivity(context: Context?): Activity? {
        var ctx = context
        while (ctx is ContextWrapper) {
            if (ctx is Activity) return ctx
            ctx = ctx.baseContext
        }
        return runCatching { ceui.lisa.activities.Shaft.getCurrentActivity() }.getOrNull()
    }
}
