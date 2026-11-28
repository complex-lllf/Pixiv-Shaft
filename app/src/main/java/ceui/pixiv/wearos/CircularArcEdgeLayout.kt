package ceui.pixiv.wearos

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.util.AttributeSet
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import androidx.annotation.DrawableRes
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/**
 * 表盘内壁「圆弧贴边」按钮容器（Samsung One UI Watch / Wear OS 原生风格）。
 *
 * <p>为什么需要它：圆屏里任何「贴左上角/右上角」的矩形顶栏、以及贴着 3 点钟边缘的悬浮按钮，
 * 都会被物理圆弧切掉一角，而且切掉的那一角根本点不到（触摸事件落在屏幕外）。
 * 想既不被裁切、又把中央画面留给插画，唯一正确的做法是**让按钮沿着圆弧走**。
 *
 * <h3>几何</h3>
 * 以表盘圆心为原点，半径 [R] = min(w,h)/2。按钮圆心落在一条半径
 * {@code orbit = R - buttonRadius - edgeMargin} 的轨道上：
 * <pre>
 *   centerX = R + orbit * cos(angle)
 *   centerY = R + orbit * sin(angle)
 * </pre>
 * 角度按屏幕坐标系（y 轴向下）取：**3 点钟 = 0°、6 点钟 = 90°、9 点钟 = 180°、12 点钟 = 270°**。
 * 这样 buttons 的外边缘正好贴着物理内壁留 [EDGE_MARGIN_DP] 的余量，既不切角也不压画面。
 *
 * <h3>触控</h3>
 * 视觉直径 [BUTTON_DIAMETER_DP]（38dp，精巧），实际子 View 是
 * [TOUCH_SIZE_DP]×[TOUCH_SIZE_DP]（46dp）的透明热区，满足 Wear OS 的 44dp 最小可点击面积；
 * 图标只有 18dp，居中显示在圆形磨砂底上。
 */
class CircularArcEdgeLayout @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0,
) : FrameLayout(context, attrs, defStyleAttr) {

    /** 子 View 的摆放角度（度，屏幕坐标系，3 点钟 = 0°）。 */
    class LayoutParams(angleDegrees: Float) : FrameLayout.LayoutParams(
        Math.round(TOUCH_SIZE_DP * contextDensity()),
        Math.round(TOUCH_SIZE_DP * contextDensity()),
    ) {
        var angle: Float = angleDegrees
    }

    private val density = resources.displayMetrics.density
    private val touchSizePx = Math.round(TOUCH_SIZE_DP * density)
    private val circleSizePx = Math.round(BUTTON_DIAMETER_DP * density)
    private val iconSizePx = Math.round(ICON_SIZE_DP * density)
    private val edgeMarginPx = Math.round(EDGE_MARGIN_DP * density)

    init {
        // 只做按钮层，本身不吃触摸事件；上层没按钮的地方事件穿透回下面的列表/插画。
        isClickable = false
        isFocusable = false
        clipChildren = false
        clipToPadding = false
        setWillNotDraw(true)
    }

    override fun generateDefaultLayoutParams(): LayoutParams = LayoutParams(ANGLE_TOP_RIGHT)

    override fun generateLayoutParams(attrs: AttributeSet?): LayoutParams =
        LayoutParams(ANGLE_TOP_RIGHT)

    /**
     * 在指定圆心角放一颗圆形按钮。
     *
     * @param angleDeg 屏幕坐标系角度：0°=3 点钟、90°=6 点钟、180°=9 点钟、270°=12 点钟
     * @return 外层热区 View（46dp），供调用方做可见性/选中态处理
     */
    @SuppressLint("ClickableViewAccessibility")
    fun addCircleButton(
        @DrawableRes iconRes: Int,
        angleDeg: Float,
        contentDesc: String,
        // 用 java.lang.Runnable 而不是 Kotlin 的 () -> Unit：Java 侧要用 lambda / 方法引用调用，
        // 而 Function0&lt;Unit&gt; 的 invoke 返回 Object，void 方法引用无法 SAM 转换。
        onClick: Runnable,
    ): View {
        val touch = FrameLayout(context).apply {
            layoutParams = LayoutParams(angleDeg)
            contentDescription = contentDesc
            isClickable = true
            isFocusable = true
            setOnClickListener { onClick.run() }
        }
        val icon = ImageView(context).apply {
            setImageResource(iconRes)
            setColorFilter(Color.WHITE)
            layoutParams = FrameLayout.LayoutParams(iconSizePx, iconSizePx, Gravity.CENTER)
        }
        val circle = FrameLayout(context).apply {
            layoutParams = FrameLayout.LayoutParams(circleSizePx, circleSizePx, Gravity.CENTER)
            background = frostedCircle()
        }
        circle.addView(icon)
        touch.addView(circle)
        addView(touch)
        return touch
    }

    /** 圆形磨砂底：半透明深色 + 1dp 微亮描边，任何插画背景上都看得清。 */
    private fun frostedCircle(): GradientDrawable = GradientDrawable().apply {
        shape = GradientDrawable.OVAL
        setColor(CIRCLE_FILL)
        setStroke(Math.max(1, Math.round(1f * density)), CIRCLE_STROKE)
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
        // 子 View 全部是固定 46dp 的方块，父容器 match_parent 即可；这里只保证布局尺寸准确。
        val count = childCount
        for (i in 0 until count) {
            val child = getChildAt(i)
            if (child.visibility == View.GONE) continue
            child.measure(
                MeasureSpec.makeMeasureSpec(touchSizePx, MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(touchSizePx, MeasureSpec.EXACTLY),
            )
        }
    }

    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        val w = right - left
        val h = bottom - top
        if (w <= 0 || h <= 0) return
        val radius = min(w, h) / 2f
        val centerX = w / 2f
        val centerY = h / 2f
        // 轨道半径 = 内接半径 - 半个按钮 - 安全边距；按钮外缘因此恰好贴住内壁。
        val orbit = (radius - circleSizePx / 2f - edgeMarginPx).coerceAtLeast(0f)
        val count = childCount
        for (i in 0 until count) {
            val child = getChildAt(i)
            val lp = child.layoutParams as? LayoutParams ?: continue
            if (child.visibility == View.GONE) continue
            val rad = Math.toRadians(lp.angle.toDouble())
            val cx = centerX + (orbit * cos(rad)).toFloat()
            val cy = centerY + (orbit * sin(rad)).toFloat()
            val half = touchSizePx / 2
            child.layout(
                Math.round(cx) - half,
                Math.round(cy) - half,
                Math.round(cx) + half,
                Math.round(cy) + half,
            )
        }
    }

    companion object {
        /** 按钮圆心轨道相对内壁的安全余量。 */
        const val EDGE_MARGIN_DP = 6f
        /** 视觉直径。 */
        const val BUTTON_DIAMETER_DP = 38f
        /** 触控热区边长（≥ Wear OS 44dp 最低标准）。 */
        const val TOUCH_SIZE_DP = 46f
        /** 图标视觉大小（保持精巧）。 */
        const val ICON_SIZE_DP = 18f

        /** 3 点钟 = 0°，6 点钟 = 90°，9 点钟 = 180°，12 点钟 = 270°。 */
        const val ANGLE_3_O_CLOCK = 0f
        const val ANGLE_6_O_CLOCK = 90f
        const val ANGLE_9_O_CLOCK = 180f
        const val ANGLE_12_O_CLOCK = 270f
        const val ANGLE_TOP_RIGHT = 305f
        const val ANGLE_TOP_LEFT = 235f

        private const val CIRCLE_FILL = 0xB3181818.toInt()
        private const val CIRCLE_STROKE = 0x33FFFFFF

        private fun contextDensity(): Float =
            android.content.res.Resources.getSystem().displayMetrics.density
    }
}
