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
    fun slowDragsAccumulateSingleStepsAndFastDragsCoverTheRange() {
        val drag = IntervalDrag(500, 200f)
        repeat(4) { drag.move(1f, 20) }
        assertEquals(501, drag.value)
        assertEquals(500, drag.move(-4f, 80))
        val medium = IntervalDrag(500, 200f).move(20f, 60)
        val fast = IntervalDrag(500, 200f).move(20f, 20)
        check(505 < medium && medium < fast)
        assertEquals(10_000, drag.move(220f, 200))
        assertEquals(9999, drag.move(-4f, 100))
        assertEquals(1, drag.move(-220f, 200))
        assertEquals(2, drag.move(16f, 240))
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
