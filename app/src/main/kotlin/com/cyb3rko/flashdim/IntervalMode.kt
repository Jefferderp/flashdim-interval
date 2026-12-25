package com.cyb3rko.flashdim

internal enum class IntervalMode(val range: IntRange) {
    TIME(1..10_000),
    BPM(10..200);

    fun period(input: String): Int? {
        val value = input.toIntOrNull()?.takeIf { it in range } ?: return null
        return if (this == TIME) value else 60_000 / value
    }
}
