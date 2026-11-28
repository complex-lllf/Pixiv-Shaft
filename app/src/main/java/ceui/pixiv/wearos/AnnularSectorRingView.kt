package ceui.pixiv.wearos

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.drawable.Drawable
import android.util.AttributeSet
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import androidx.annotation.DrawableRes
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.sin

/**
 * 同心圆环扇区轮盘（Annular Sector Ring Wheel）。
 *
 * <p>整块屏幕最外圈是一条 [RING_WIDTH_DP] 宽的圆环带，按功能项数量**等分**成若干
 * 无缝衔接的圆环扇区，每个扇区就是一颗贴合表盘弧度的按钮；圆环带以内
 * （半径 `R_inner = R_outer - 34dp`）是纯净的圆形内容区，触摸事件完全透传。
 *
 * <pre>
 *   R_outer = min(w, h) / 2           // 紧贴物理内壁
 *   R_inner = R_outer - 34dp          // 中央内容区
 *   sweep   = 360f / N                // 每个扇区
 *   start_i = baseAngle + i * sweep   // baseAngle 默认 -112.5°，使顶部正中是一整个扇区
 * </pre>
 *
 * 角度约定：3 点钟 = 0°、6 点钟 = 90°、9 点钟 = 180°、12 点钟 = 270°。
 *
 * <p>扇区之间留 1.5° 纯黑缝隙形成机械刻度感；选中/按下的扇区用 Material 3 主色容器
 * `#381E72` + 图标 `#D0BCFF`，其余扇区 `#1B1C20` + `#C4C7C5`。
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
    private val gapDeg = GAP_DEG

    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 0.8f * density
    }
    private val path = Path()
    private val outerRect = RectF()
    private val innerRect = RectF()

    private var selectedIndex = 0
    private var pressedIndex = -1

    init {
        setWillNotDraw(false)
        isClickable = false
        isFocusable = false
    }

    /** 追加一个扇区（按调用顺序排布，最多 12 个）。 */
    fun addItem(@DrawableRes iconRes: Int, label: String, onClick: Runnable) {
        val icon = runCatching {
            androidx.core.content.ContextCompat.getDrawable(context, iconRes)?.mutate()
        }.getOrNull()
        items.add(Item(icon, label, onClick))
        invalidate()
    }

    /** 兼容旧调用点：角度参数被忽略，扇区按调用顺序等分整圈。 */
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

    /**
     * 第 0 个扇区的起始角。默认 `-90 - sweep/2`：无论 8 等分还是 4 等分，
     * 第 0 项都严格居中在 12 点钟正上方（-90° 即屏幕坐标系的正上方）。
     */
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
        outerRect.set(cx - outerR, cy - outerR, cx + outerR, cy + outerR)
        innerRect.set(cx - innerR, cy - innerR, cx + innerR, cy + innerR)
        val midR = (innerR + outerR) / 2f
        val half = iconSizePx / 2f

        items.indices.forEach { index ->
            val (start, sweep) = sectorOf(index)
            val isActive = index == selectedIndex
            val isPressed = index == pressedIndex
            fillPaint.color = when {
                isPressed -> themeColor(com.google.android.material.R.attr.colorSecondaryContainer, 0xFF4F378B.toInt())
                isActive -> themeColor(com.google.android.material.R.attr.colorSecondaryContainer, 0xFF381E72.toInt())
                else -> themeColor(com.google.android.material.R.attr.colorSurfaceContainer, 0xFF1B1C20.toInt())
            }
            path.reset()
            path.arcTo(outerRect, start + gapDeg, sweep - gapDeg * 2f, true)
            path.arcTo(innerRect, start + sweep - gapDeg, -(sweep - gapDeg * 2f), false)
            path.close()
            canvas.drawPath(path, fillPaint)
            canvas.drawPath(path, strokePaint)

            val icon = items[index].icon ?: return@forEach
            icon.setTint(
                if (isActive || isPressed) {
                    themeColor(com.google.android.material.R.attr.colorOnSecondaryContainer, 0xFFD0BCFF.toInt())
                } else {
                    themeColor(com.google.android.material.R.attr.colorOnSurfaceVariant, 0xFFC4C7C5.toInt())
                },
            )
            val rad = Math.toRadians((start + sweep / 2f).toDouble())
            val ix = cx + (midR * cos(rad)).toFloat()
            val iy = cy + (midR * sin(rad)).toFloat()
            icon.setBounds(
                (ix - half).toInt(), (iy - half).toInt(),
                (ix + half).toInt(), (iy + half).toInt(),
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
        val innerR = outerR - ringWidthPx
        // 内圆内容区：完全不拦截，滑动 / 缩放照常
        if (dist < innerR) {
            if (pressedIndex != -1) {
                pressedIndex = -1
                invalidate()
            }
            return false
        }
        if (dist > outerR + density) {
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


    /** 从当前主题解析官方 M3 色槽；解析失败退回调用方给的兜底色。 */
    private fun themeColor(attrRes: Int, fallback: Int): Int = runCatching {
        com.google.android.material.color.MaterialColors.getColor(context, attrRes, fallback)
    }.getOrDefault(fallback)

    companion object {
        /** 圆环带宽度：34dp。 */
        const val RING_WIDTH_DP = 34f
        /** 图标视觉尺寸。 */
        const val ICON_SIZE_DP = 15f
        /** 扇区之间留出的单侧缝隙角度（视觉上共 3°）。 */
        const val GAP_DEG = 1.5f
        /** 起始角：让 12 点钟方向正好落在一个扇区的正中。 */
        /** 旧默认值保留为参考；实际用 [AnnularSectorRingView.itemBaseAngle] 计算。 */
        const val LEGACY_BASE_ANGLE = -112.5f

    }
}
