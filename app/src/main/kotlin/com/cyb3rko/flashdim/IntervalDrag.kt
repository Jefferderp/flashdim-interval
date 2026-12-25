package com.cyb3rko.flashdim

import kotlin.math.abs
import kotlin.math.roundToInt

/** One gesture; keep fractional milliseconds so small movements are never lost. */
internal class IntervalDrag(start: Int) {
    private var position = start.toFloat()
    val value get() = position.roundToInt()

    fun move(deltaDp: Float, elapsedMs: Long): Int {
        // 4 dp per millisecond at low speed, up to the full range in a 200 dp swipe.
        val speed = abs(deltaDp) / elapsedMs.coerceAtLeast(1)
        val ramp = ((speed - 0.15f) / 0.85f).coerceIn(0f, 1f)
        val gain = 0.25f + 49.75f * ramp * ramp * ramp
        val range = IntervalMode.TIME.range
        position = (position + deltaDp * gain).coerceIn(range.first.toFloat(), range.last.toFloat())
        return value
    }
}
