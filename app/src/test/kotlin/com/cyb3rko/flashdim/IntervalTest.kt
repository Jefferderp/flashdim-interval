package com.cyb3rko.flashdim

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class IntervalTest {
    @Test
    fun pulsesFitEvenAtOneMillisecond() {
        assertEquals(500_000L, IntervalHandler.onTimeNanos(1))
        assertEquals(24_500_000L, IntervalHandler.onTimeNanos(49))
        assertEquals(50_000_000L, IntervalHandler.onTimeNanos(500))
    }

    @Test
    fun stopAndRestartDoNotLeaveAnOldTimerOrALitTorch() {
        val states = java.util.concurrent.LinkedBlockingQueue<Boolean>()
        val handler = IntervalHandler { states.add(it) }
        fun next() = states.poll(2, java.util.concurrent.TimeUnit.SECONDS)
        try {
            handler.start(10_000) { throw it }
            assertEquals(true, next())
            handler.stop()
            handler.start(1) { throw it }
            assertEquals(false, next())
            assertEquals(true, next())
            assertEquals(false, next())
        } finally {
            handler.close()
        }
    }

    @Test
    fun equalDistancesMultiplyTimeAndEveryExactValueRoundTrips() {
        val expected = listOf(1, 3, 10, 32, 100, 316, 1000, 3162, 10000)
        assertEquals(expected, (0..8).map { IntervalScale.millis(it / 8f) })
        for (ms in 1..10_000) {
            assertEquals(ms, IntervalScale.millis(IntervalScale.fraction(ms)))
        }
    }

    @Test
    fun everyMillisecondIsValidButBpmStillHasItsOwnRange() {
        for (ms in 1..10_000) assertEquals(ms, IntervalMode.TIME.period(ms.toString()))
        for (invalid in listOf("", "1.5", "-1", "0", "10001", "999999999999")) {
            assertNull(IntervalMode.TIME.period(invalid))
        }
        assertNull(IntervalMode.BPM.period("9"))
        assertEquals(6000, IntervalMode.BPM.period("10"))
        assertEquals(300, IntervalMode.BPM.period("200"))
        assertNull(IntervalMode.BPM.period("201"))
    }
}
