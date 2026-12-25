package com.cyb3rko.flashdim.modals

import android.content.Context
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.ViewConfiguration
import androidx.appcompat.widget.AppCompatSeekBar
import com.cyb3rko.flashdim.IntervalDrag
import com.cyb3rko.flashdim.IntervalMode
import kotlin.math.abs
import kotlin.math.roundToInt

/** Tap for an absolute position, or scrub from anywhere without jumping to the finger. */
internal class IntervalSlider(context: Context, attrs: AttributeSet) : AppCompatSeekBar(context, attrs) {
    private val slop = ViewConfiguration.get(context).scaledTouchSlop
    private var lastX = 0f
    private var lastTime = 0L
    private var drag: IntervalDrag? = null

    init {
        max = IntervalMode.TIME.range.last
        min = IntervalMode.TIME.range.first
        keyProgressIncrement = 1
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (!isEnabled) return false
        val rtl = layoutDirection == LAYOUT_DIRECTION_RTL
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                lastX = event.x
                lastTime = event.eventTime
                isPressed = true
            }
            MotionEvent.ACTION_MOVE, MotionEvent.ACTION_UP -> {
                val dx = event.x - lastX
                if (drag == null && abs(dx) > slop) {
                    parent.requestDisallowInterceptTouchEvent(true)
                    drag = IntervalDrag(progress)
                }
                val gesture = drag
                if (gesture != null) {
                    val delta = (if (rtl) -dx else dx) / resources.displayMetrics.density
                    progress = gesture.move(delta, event.eventTime - lastTime)
                    lastX = event.x
                    lastTime = event.eventTime
                } else if (event.actionMasked == MotionEvent.ACTION_UP) {
                    val track = (width - paddingLeft - paddingRight).coerceAtLeast(1)
                    val fraction = ((event.x - paddingLeft) / track).coerceIn(0f, 1f)
                    progress = min + ((if (rtl) 1f - fraction else fraction) * (max - min)).roundToInt()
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
        drag = null
        parent.requestDisallowInterceptTouchEvent(false)
    }
}
