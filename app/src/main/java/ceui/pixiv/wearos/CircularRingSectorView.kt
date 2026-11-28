package ceui.pixiv.wearos

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.drawable.Drawable
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import androidx.annotation.DrawableRes
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.sin

/**
 * 表盘外环「扇形分区」控件（Segmented Ring Arc Bar）。
 *
 * <p>整块屏幕最外圈是一圈 [RING_THICKNESS_DP] 厚的圆环，圆环按角度切成连续扇区，
 * 每个扇区就是一个可点区域。中央 `outerR - ringThickness` 半径内的圆区完全空出来，
 * 留给插画 / 大图 / 列表，手指落在中央时本控件不消费事件。
 *
 * <h3>几何</h3>
 * <pre>
 *   outerR = min(w, h) / 2          // 紧贴表盘物理圆周
 *   innerR = outerR - 36dp          // 中央可视圆区
 *   圆环绘制半径 = (outerR + innerR) / 2
 * </pre>
 * 角度约定：3 点钟 = 0°，6 点钟 = 90°，9 点钟 = 180°，12 点钟 = 270°。
 *
 * <h3>触控</h3>
 * 命中判定用极坐标：`dist = hypot(dx, dy)`、`angle = atan2(dy, dx)`。
 * `dist < innerR - 6dp` 直接返回 false，事件透传给下层列表 / 缩放手势 —— 这是「不挡插画」的关键。
 */
class CircularRingSectorView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0,
) : View(context, attrs, defStyleAttr) {

    private class Sector(
        val startAngle: Float,
        val sweepAngle: Float,
        val icon: Drawable?,
        val label: String,
        val onClick: Runnable,
    )

    private val sectors = ArrayList<Sector>()
    private val density = resources.displayMetrics.density
    private val ringThicknessPx = RING_THICKNESS_DP * density
    private val iconSizePx = ICON_SIZE_DP * density
    private val innerTouchSlopPx = 6f * density

    private val arcPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = ringThicknessPx
    }
    private val edgePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1f * density
        color = EDGE_COLOR
    }
    private val rect = RectF()
    private val edgeRect = RectF()

    private var pressedIndex = -1

    init {
        setWillNotDraw(false)
        isClickable = false
        isFocusable = false
    }

    /**
     * 追加一个以 [centerAngleDeg] 为角平分线的扇区（默认跨度 [DEFAULT_SWEEP_DEG]）。
     *
     * @param onClick 用 java.lang.Runnable 以便 Java 侧直接用 lambda / 方法引用
     */
    fun addCircleButton(
        @DrawableRes iconRes: Int,
        centerAngleDeg: Float,
        label: String,
        onClick: Runnable,
    ) {
        addSector(iconRes, centerAngleDeg - DEFAULT_SWEEP_DEG / 2f, DEFAULT_SWEEP_DEG, label, onClick)
    }

    /** 追加一个显式区间 [startAngleDeg, startAngleDeg + sweepDeg] 的扇区。 */
    fun addSector(
        @DrawableRes iconRes: Int,
        startAngleDeg: Float,
        sweepDeg: Float,
        label: String,
        onClick: Runnable,
    ) {
        val icon = runCatching {
            androidx.core.content.ContextCompat.getDrawable(context, iconRes)?.mutate()?.apply {
                setTint(Color.WHITE)
            }
        }.getOrNull()
        sectors.add(Sector(startAngleDeg, sweepDeg, icon, label, onClick))
        invalidate()
    }

    fun clearSectors() {
        sectors.clear()
        pressedIndex = -1
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (sectors.isEmpty()) return
        val cx = width / 2f
        val cy = height / 2f
        val outerR = min(width, height) / 2f
        val innerR = outerR - ringThicknessPx
        val midR = (outerR + innerR) / 2f
        rect.set(cx - midR, cy - midR, cx + midR, cy + midR)
        edgeRect.set(cx - innerR, cy - innerR, cx + innerR, cy + innerR)

        sectors.forEachIndexed { index, sector ->
            arcPaint.color = if (index == pressedIndex) PRESSED_COLOR else NORMAL_COLOR
            // 相邻扇区之间留 1° 缝隙（两边各省略 1°，视觉上就是 2°）
            canvas.drawArc(rect, sector.startAngle + 1f, sector.sweepAngle - 2f, false, arcPaint)
        }
        // 内环边缘 1dp 微亮描边
        canvas.drawArc(edgeRect, 0f, 360f, false, edgePaint)

        val half = iconSizePx / 2f
        sectors.forEach { sector ->
            val icon = sector.icon ?: return@forEach
            val rad = Math.toRadians((sector.startAngle + sector.sweepAngle / 2f).toDouble())
            val ix = cx + (midR * cos(rad)).toFloat()
            val iy = cy + (midR * sin(rad)).toFloat()
            icon.setBounds(
                (ix - half).toInt(),
                (iy - half).toInt(),
                (ix + half).toInt(),
                (iy + half).toInt(),
            )
            icon.draw(canvas)
        }
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (sectors.isEmpty()) return false
        val cx = width / 2f
        val cy = height / 2f
        val dx = event.x - cx
        val dy = event.y - cy
        val dist = hypot(dx, dy)
        val outerR = min(width, height) / 2f
        val innerR = outerR - ringThicknessPx
        // 中央看图区：完全不拦截，事件透传给列表 / 缩放手势
        if (dist < innerR - innerTouchSlopPx) {
            if (pressedIndex != -1) {
                pressedIndex = -1
                invalidate()
            }
            return false
        }
        val angle = (((Math.toDegrees(atan2(dy, dx).toDouble()) + 360.0) % 360.0)).toFloat()
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                val hit = indexAt(angle)
                if (hit < 0) return false
                pressedIndex = hit
                invalidate()
                return true
            }
            MotionEvent.ACTION_UP -> {
                val hit = indexAt(angle)
                val pressed = pressedIndex
                pressedIndex = -1
                invalidate()
                if (hit >= 0 && hit == pressed) {
                    sectors[hit].onClick.run()
                    return true
                }
                return dist <= outerR
            }
            MotionEvent.ACTION_CANCEL -> {
                pressedIndex = -1
                invalidate()
                return true
            }
        }
        return dist <= outerR
    }

    private fun indexAt(angle: Float): Int {
        sectors.forEachIndexed { index, sector ->
            val start = ((sector.startAngle % 360f) + 360f) % 360f
            val end = start + sector.sweepAngle
            val a = if (angle < start) angle + 360f else angle
            if (a in start..end) return index
        }
        return -1
    }

    companion object {
        /** 圆环厚度：外缘往内 36dp 都是可点区域。 */
        const val RING_THICKNESS_DP = 36f
        /** 单个扇区默认跨度。 */
        const val DEFAULT_SWEEP_DEG = 36f
        /** 图标视觉尺寸。 */
        const val ICON_SIZE_DP = 18f

        private const val NORMAL_COLOR = 0xCC161616.toInt()
        private const val PRESSED_COLOR = 0xE62D2D2D.toInt()
        private const val EDGE_COLOR = 0x33FFFFFF
    }
}
