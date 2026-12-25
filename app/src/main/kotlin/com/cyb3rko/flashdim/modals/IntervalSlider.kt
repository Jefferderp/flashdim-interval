package com.cyb3rko.flashdim.modals

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.util.AttributeSet
import android.util.TypedValue
import android.view.MotionEvent
import android.view.ViewConfiguration
import androidx.appcompat.widget.AppCompatSeekBar
import com.cyb3rko.flashdim.IntervalMode
import com.cyb3rko.flashdim.IntervalScale
import com.cyb3rko.flashdim.R
import com.google.android.material.R as MaterialR
import com.google.android.material.color.MaterialColors
import kotlin.math.abs
import kotlin.math.roundToInt

/** Keep native keyboard and accessibility values in ms; draw and hit-test in decades. */
internal class IntervalSlider(context: Context, attrs: AttributeSet) : AppCompatSeekBar(context, attrs) {
    private val dp = resources.displayMetrics.density
    private val inset = 20 * dp
    private val track get() = (width - 2 * inset).coerceAtLeast(1f)
    private val rtl get() = layoutDirection == LAYOUT_DIRECTION_RTL
    private val accent = MaterialColors.getColor(this, androidx.appcompat.R.attr.colorPrimary)
    private val ink = MaterialColors.getColor(this, MaterialR.attr.colorOnPrimary)
    private val muted = MaterialColors.getColor(this, MaterialR.attr.colorOnSurfaceVariant)
    private val rail = MaterialColors.getColor(this, MaterialR.attr.colorOutline)
    private val labels = resources.getStringArray(R.array.interval_scale)
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
    private val labelSize = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 12f, resources.displayMetrics)
    private val labelSlop = ViewConfiguration.get(context).scaledTouchSlop
    private var downX = 0f
    private var downY = 0f
    private var tracking = false
    // Several pixels can represent the same whole millisecond. Keep the precise
    // position until another control selects a different interval.
    private var handleMs = 0
    private var handleFraction = 0f

    private fun currentFraction(): Float {
        if (handleMs != progress) {
            handleMs = progress
            handleFraction = IntervalScale.fraction(handleMs)
        }
        return handleFraction
    }

    init {
        max = IntervalMode.TIME.range.last
        min = IntervalMode.TIME.range.first
        keyProgressIncrement = 1
        background = null
        thumb = null
    }

    private fun xAt(fraction: Float) = inset + track * (if (rtl) 1f - fraction else fraction)

    override fun onDraw(canvas: Canvas) {
        val y = 23 * dp
        val fraction = currentFraction()
        val x = xAt(fraction)
        paint.strokeCap = Paint.Cap.ROUND
        paint.strokeWidth = 8 * dp
        paint.color = rail
        canvas.drawLine(inset, y, width - inset, y, paint)
        paint.color = accent
        canvas.drawLine(xAt(0f), y, x, y, paint)
        paint.textSize = labelSize.coerceAtMost(minOf(16 * dp, track / 15))
        labels.forEachIndexed { i, label ->
            val tick = xAt(i / 4f)
            paint.color = if (i / 4f <= fraction) ink else muted
            canvas.drawCircle(tick, y, 2 * dp, paint)
            paint.color = if (abs(tick - x) < dp) accent else muted
            canvas.drawText(label, tick, 56 * dp, paint)
        }
        paint.color = accent
        if (isPressed || isFocused) {
            paint.alpha = 55
            canvas.drawCircle(x, y, 20 * dp, paint)
            paint.color = accent
        }
        canvas.drawCircle(x, y, 13 * dp, paint)
        paint.color = ink
        paint.strokeWidth = 2 * dp
        for (i in -1..1) {
            val grip = x + i * 4 * dp
            canvas.drawLine(grip, y - 4 * dp, grip, y + 4 * dp, paint)
        }
    }

    private fun seek(x: Float, labelTap: Boolean = false) {
        val physical = ((x - inset) / track).coerceIn(0f, 1f)
        val fraction = if (rtl) 1f - physical else physical
        val target = if (labelTap) (fraction * 4).roundToInt() / 4f else fraction
        handleFraction = target
        handleMs = IntervalScale.millis(target)
        progress = handleMs
        invalidate()
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (!isEnabled) return false
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = event.x
                downY = event.y
                isPressed = true
            }
            MotionEvent.ACTION_MOVE, MotionEvent.ACTION_UP -> {
                if (!isPressed) return true
                val dx = abs(event.x - downX)
                val labelTap = downY >= 43 * dp
                if (!tracking && dx > abs(event.y - downY) && (!labelTap || dx > labelSlop)) {
                    parent.requestDisallowInterceptTouchEvent(true)
                    tracking = true
                }
                if (tracking) {
                    seek(event.x)
                } else if (event.actionMasked == MotionEvent.ACTION_UP) {
                    // A stationary tap on the handle must not disturb an exact typed value.
                    if (labelTap || abs(downX - xAt(currentFraction())) > 16 * dp) {
                        seek(event.x, labelTap)
                    }
                    performClick()
                }
                if (event.actionMasked == MotionEvent.ACTION_UP) finishGesture()
            }
            MotionEvent.ACTION_POINTER_DOWN, MotionEvent.ACTION_CANCEL -> finishGesture()
        }
        return true
    }

    private fun finishGesture() {
        isPressed = false
        tracking = false
        parent.requestDisallowInterceptTouchEvent(false)
    }
}
