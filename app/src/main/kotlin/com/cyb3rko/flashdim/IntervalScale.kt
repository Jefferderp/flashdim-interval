package com.cyb3rko.flashdim

import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.roundToInt

/** Each quarter of the track multiplies the interval by ten, from 1 ms to 10 s. */
internal object IntervalScale {
    fun fraction(ms: Int) = (log10(ms.toDouble()) / 4.0).toFloat()
    fun millis(fraction: Float) = 10.0.pow(4.0 * fraction.coerceIn(0f, 1f)).roundToInt()
}
