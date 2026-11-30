package io.legado.app.ui.book.read

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.view.MotionEvent
import android.view.View
import android.view.animation.DecelerateInterpolator
import androidx.core.graphics.ColorUtils
import io.legado.app.lib.theme.accentColor
import io.legado.app.R
import io.legado.app.utils.dpToPx
import io.legado.app.utils.getCompatColor
import kotlin.math.abs

/**
 * Rizum: which of the page's 段评 the window shows. The current one is a short capsule in the accent colour, the
 * others small faded dots; the capsule slides when the paragraph changes. A tap on a dot picks it.
 */
class RizumPageDots(context: Context) : View(context) {

    var onPick: ((Int) -> Unit)? = null

    private var count = 0
    private var position = 0f
    private var animator: ValueAnimator? = null
    private val dot = 5.dpToPx().toFloat()
    private val capsule = 14.dpToPx().toFloat()
    private val gap = 5.dpToPx().toFloat()
    private val accent = context.accentColor
    private val faded = ColorUtils.setAlphaComponent(context.getCompatColor(R.color.secondaryText), 0x4D)
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rect = RectF()

    fun show(count: Int, current: Int) {
        val animate = this.count == count && count > 1
        this.count = count
        animator?.cancel()
        if (!animate) {
            position = current.toFloat()
            requestLayout()
            invalidate()
            return
        }
        animator = ValueAnimator.ofFloat(position, current.toFloat()).apply {
            duration = 220
            interpolator = DecelerateInterpolator()
            addUpdateListener {
                position = it.animatedValue as Float
                invalidate()
            }
            start()
        }
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val width = if (count < 1) 0f else capsule + (count - 1) * (dot + gap)
        setMeasuredDimension(width.toInt() + paddingLeft + paddingRight, (dot * 3).toInt())
    }

    override fun onDraw(canvas: Canvas) {
        val cy = height / 2f
        var x = paddingLeft.toFloat()
        for (i in 0 until count) {
            // 0 for a dot, 1 for the capsule, in between while it slides.
            val t = (1f - abs(position - i)).coerceIn(0f, 1f)
            val w = dot + (capsule - dot) * t
            paint.color = ColorUtils.blendARGB(faded, accent, t)
            rect.set(x, cy - dot / 2, x + w, cy + dot / 2)
            canvas.drawRoundRect(rect, dot / 2, dot / 2, paint)
            x += w + gap
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (count < 2) return false
        if (event.action == MotionEvent.ACTION_UP) {
            val step = (width - paddingLeft - paddingRight).toFloat() / count
            val i = ((event.x - paddingLeft) / step).toInt().coerceIn(0, count - 1)
            onPick?.invoke(i)
        }
        return true
    }
}
