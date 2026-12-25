package com.cyb3rko.flashdim

import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.roundToInt

/** Equal space per decade, from 1 ms to 10 s. Only round for display/output. */
internal class IntervalDrag(start: Int, private val widthDp: Float) {
    private var position = start.toDouble()
    val value get() = position.roundToInt()

    fun move(deltaDp: Float, elapsedMs: Long): Int {
        val speed = abs(deltaDp) / elapsedMs.coerceAtLeast(1)
        val ramp = ((speed - 0.15f) / 0.55f).coerceIn(0f, 1f)
        // Slow: at most 1 ms per 4 dp. Fast: follow the visible scale 1:1.
        val full = millis(fraction(position) + deltaDp / widthDp) - position
        val limit = abs(deltaDp) * 0.25
        val fine = full.coerceIn(-limit, limit)
        position += fine + (full - fine) * ramp * ramp
        return value
    }

    companion object {
        fun fraction(ms: Double) = log10(ms) / 4.0
        fun millis(fraction: Double) = 10.0.pow(4.0 * fraction.coerceIn(0.0, 1.0))
    }
}
