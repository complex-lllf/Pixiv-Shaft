package ceui.pixiv.wearos

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.drawable.Drawable
import android.util.AttributeSet
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import androidx.annotation.DrawableRes
import androidx.core.graphics.ColorUtils
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.sin

/**
 * 表盘外圈「弧形胶囊」导航条（Wear OS / Material 3 轻盈通透风格）。
 *
 * <h3>视觉规则</h3>
 * <ul>
 *   <li>环带只有 [RING_WIDTH_DP] = 24dp，**不画任何实体描边**，最大程度把画面让给插画；</li>
 *   <li>未选中扇区只铺 28% 透明纯黑（[INACTIVE_FILL]）＋浅灰半透明小图标（13dp），
 *       几乎隐形，插画一路铺到物理边缘；</li>
 *   <li>选中 / 按压的扇区用 {@code Paint.Cap.ROUND} 画成**弯成弧的圆角胶囊**，
 *       颜色取官方色槽 {@code colorSecondaryContainer}，图标取 {@code colorOnSecondaryContainer}
 *       （M3 柔和紫调 #4A4458 / #E8DEF8）—— 没有任何直角切口；</li>
 *   <li>相邻胶囊之间留 10° 呼吸间隙（两端各省 [GAP_DEG]）。</li>
 * </ul>
 *
 * <h3>几何与触控</h3>
 * 圆心取视图中心，{@code outerR = min(w,h)/2}、{@code innerR = outerR - 24dp}、
 * {@code midR} 为中径。角度：3 点钟 = 0°、6 点钟 = 90°、9 点钟 = 180°、12 点钟 = 270°；
 * 第 0 项的角平分线默认严格落在 12 点钟。触控带比视觉环两侧各厚 12dp，细环也点得中；
 * 手指落在内圆区域时本控件返回 false，滑动 / 双指缩放完全透传。
 */
class AnnularSectorRingView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0,
) : View(context, attrs, defStyleAttr) {

    private class Item(
        val icon: Drawable?,
        val label: String,
        val onClick: Runnable,
    )

    private val items = ArrayList<Item>()
    private val density = resources.displayMetrics.density
    private val ringWidthPx = RING_WIDTH_DP * density
    private val iconSizePx = ICON_SIZE_DP * density
    private val touchSlackPx = 12f * density

    private val arcPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = ringWidthPx
        strokeCap = Paint.Cap.ROUND
    }
    private val rect = RectF()

    private var selectedIndex = 0
    private var pressedIndex = -1

    init {
        setWillNotDraw(false)
        isClickable = false
        isFocusable = false
    }

    /** 追加一个扇区（按调用顺序等分整圈）。 */
    fun addItem(@DrawableRes iconRes: Int, label: String, onClick: Runnable) {
        val icon = runCatching {
            androidx.core.content.ContextCompat.getDrawable(context, iconRes)?.mutate()
        }.getOrNull()
        items.add(Item(icon, label, onClick))
        invalidate()
    }

    /** 兼容旧调用点：角度参数被忽略，扇区按调用顺序等分。 */
    fun addCircleButton(
        @DrawableRes iconRes: Int,
        centerAngleDeg: Float,
        label: String,
        onClick: Runnable,
    ) = addItem(iconRes, label, onClick)

    fun clearItems() {
        items.clear()
        pressedIndex = -1
        invalidate()
    }

    fun setSelectedIndex(index: Int) {
        if (selectedIndex == index) return
        selectedIndex = index
        invalidate()
    }

    fun getSelectedIndex(): Int = selectedIndex

    /** 第 0 个扇区的起始角；为空时按 {@code -90 - sweep/2} 计算，使第 0 项居中于 12 点钟。 */
    var itemBaseAngle: Float? = null

    private fun baseAngle(): Float {
        itemBaseAngle?.let { return it }
        if (items.isEmpty()) return -90f
        return -90f - (360f / items.size) / 2f
    }

    private fun sectorOf(index: Int): Pair<Float, Float> {
        val sweep = 360f / items.size
        return (baseAngle() + index * sweep) to sweep
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (items.isEmpty()) return
        val cx = width / 2f
        val cy = height / 2f
        val outerR = min(width, height) / 2f
        val innerR = outerR - ringWidthPx
        val midR = (innerR + outerR) / 2f
        rect.set(cx - midR, cy - midR, cx + midR, cy + midR)
        val iconHalf = iconSizePx / 2f

        val activeFill = themeColor(
            com.google.android.material.R.attr.colorSecondaryContainer,
            0xFF4A4458.toInt(),
        )
        val activeIcon = themeColor(
            com.google.android.material.R.attr.colorOnSecondaryContainer,
            0xFFE8DEF8.toInt(),
        )
        val normalIcon = themeColor(
            com.google.android.material.R.attr.colorOnSurfaceVariant,
            0xFFC4C7C5.toInt(),
        )

        items.indices.forEach { index ->
            val (start, sweep) = sectorOf(index)
            val isActive = index == selectedIndex
            val isPressed = index == pressedIndex
            arcPaint.color = when {
                isPressed -> activeFill
                isActive -> activeFill
                else -> INACTIVE_FILL
            }
            val drawSweep = (sweep - GAP_DEG * 2f).coerceAtLeast(1f)
            canvas.drawArc(rect, start + GAP_DEG, drawSweep, false, arcPaint)

            val icon = items[index].icon ?: return@forEach
            icon.setTint(
                if (isActive || isPressed) {
                    activeIcon
                } else {
                    ColorUtils.setAlphaComponent(normalIcon, 0x99)
                },
            )
            val rad = Math.toRadians((start + sweep / 2f).toDouble())
            val ix = cx + (midR * cos(rad)).toFloat()
            val iy = cy + (midR * sin(rad)).toFloat()
            icon.setBounds(
                (ix - iconHalf).toInt(), (iy - iconHalf).toInt(),
                (ix + iconHalf).toInt(), (iy + iconHalf).toInt(),
            )
            icon.draw(canvas)
        }
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (items.isEmpty()) return false
        val cx = width / 2f
        val cy = height / 2f
        val dx = event.x - cx
        val dy = event.y - cy
        val dist = hypot(dx, dy)
        val outerR = min(width, height) / 2f
        val innerR = outerR - ringWidthPx - touchSlackPx
        if (dist < innerR) {
            if (pressedIndex != -1) {
                pressedIndex = -1
                invalidate()
            }
            return false
        }
        if (dist > outerR + touchSlackPx) {
            if (pressedIndex != -1) {
                pressedIndex = -1
                invalidate()
            }
            return false
        }
        val angle = ((Math.toDegrees(atan2(dy, dx).toDouble()) + 360.0) % 360.0).toFloat()
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                pressedIndex = indexAt(angle)
                if (pressedIndex < 0) return false
                invalidate()
                return true
            }
            MotionEvent.ACTION_UP -> {
                val hit = indexAt(angle)
                val pressed = pressedIndex
                pressedIndex = -1
                invalidate()
                if (hit >= 0 && hit == pressed) {
                    performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                    selectedIndex = hit
                    items[hit].onClick.run()
                    return true
                }
                return true
            }
            MotionEvent.ACTION_CANCEL -> {
                pressedIndex = -1
                invalidate()
                return true
            }
        }
        return true
    }

    private fun indexAt(angle: Float): Int {
        if (items.isEmpty()) return -1
        val sweep = 360f / items.size
        var a = angle - baseAngle()
        while (a < 0f) a += 360f
        val index = (a / sweep).toInt()
        return if (index in items.indices) index else -1
    }

    /** 从当前主题解析官方 M3 色槽；解析失败退回兜底色。 */
    private fun themeColor(attrRes: Int, fallback: Int): Int = runCatching {
        com.google.android.material.color.MaterialColors.getColor(context, attrRes, fallback)
    }.getOrDefault(fallback)

    companion object {
        /** 环带宽度：24dp（克制，把画面让给插画）。 */
        const val RING_WIDTH_DP = 24f
        /** 图标视觉尺寸：13dp。 */
        const val ICON_SIZE_DP = 13f
        /** 相邻胶囊之间单侧留出的角度（合计 10°）。 */
        const val GAP_DEG = 5f
        /** 旧默认起始角，仅作参考。 */
        const val LEGACY_BASE_ANGLE = -112.5f

        /** 未选中：28% 透明纯黑磨砂，几乎隐形。 */
        private const val INACTIVE_FILL = 0x47000000
    }
}
