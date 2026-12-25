package com.cyb3rko.flashdim.modals

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.util.AttributeSet
import android.util.TypedValue
import android.view.MotionEvent
import android.view.ViewConfiguration
import androidx.appcompat.widget.AppCompatSeekBar
import com.cyb3rko.flashdim.IntervalDrag
import com.cyb3rko.flashdim.IntervalMode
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
    private val slop = ViewConfiguration.get(context).scaledTouchSlop
    private var lastX = 0f
    private var lastTime = 0L
    private var drag: IntervalDrag? = null
    private var grabbed = false
    private var tracking = false

    init {
        max = IntervalMode.TIME.range.last
        min = IntervalMode.TIME.range.first
        keyProgressIncrement = 1
        background = null
        thumb = null
    }

    private fun xAt(fraction: Float) = inset + track * (if (rtl) 1f - fraction else fraction)
    private val handle get() = xAt(IntervalDrag.fraction(progress.toDouble()).toFloat())

    override fun onDraw(canvas: Canvas) {
        val y = 23 * dp
        val fraction = IntervalDrag.fraction(progress.toDouble()).toFloat()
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

    private fun seek(x: Float, snapRadius: Float) {
        val fraction = ((x - inset) / track).coerceIn(0f, 1f)
        val nearest = (fraction * 4).roundToInt() / 4f
        val target = if (abs(fraction - nearest) * track < snapRadius) nearest else fraction
        progress = IntervalDrag.millis(if (rtl) 1.0 - target else target.toDouble()).roundToInt()
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (!isEnabled) return false
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                lastX = event.x
                lastTime = event.eventTime
                grabbed = abs(lastX - handle) <= 16 * dp && event.y < 43 * dp
                isPressed = true
            }
            MotionEvent.ACTION_MOVE, MotionEvent.ACTION_UP -> {
                if (!isPressed) return true
                val dx = event.x - lastX
                if (!tracking && abs(dx) > slop) {
                    parent.requestDisallowInterceptTouchEvent(true)
                    tracking = true
                    if (grabbed) drag = IntervalDrag(progress, track / dp)
                }
                if (tracking) {
                    val gesture = drag
                    if (gesture == null) {
                        seek(event.x, 0f)
                    } else {
                        progress = gesture.move((if (rtl) -dx else dx) / dp, event.eventTime - lastTime)
                    }
                    lastX = event.x
                    lastTime = event.eventTime
                } else if (event.actionMasked == MotionEvent.ACTION_UP) {
                    if (!grabbed) seek(event.x, if (event.y >= 43 * dp) 20 * dp else 8 * dp)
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
        drag = null
        parent.requestDisallowInterceptTouchEvent(false)
    }
}
