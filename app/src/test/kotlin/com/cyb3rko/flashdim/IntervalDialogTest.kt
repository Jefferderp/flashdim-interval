package com.cyb3rko.flashdim

import android.app.Application
import android.os.Looper
import android.view.MotionEvent
import android.view.View
import androidx.appcompat.app.AppCompatActivity
import com.cyb3rko.flashdim.databinding.DialogIntervalBinding
import com.cyb3rko.flashdim.modals.IntervalDialog
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.LooperMode
import org.robolectric.shadows.ShadowDialog
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = "mdpi")
class IntervalDialogTest {
    private lateinit var ui: DialogIntervalBinding
    private var onBlink: (Boolean) -> Unit = {}

    @Before
    fun open() {
        val controller = Robolectric.buildActivity(AppCompatActivity::class.java)
        controller.get().setTheme(R.style.AppTheme)
        IntervalDialog.show(controller.setup().get()) { onBlink(it) }
        shadowOf(Looper.getMainLooper()).idle()
        ui = DialogIntervalBinding.bind(ShadowDialog.getLatestDialog().findViewById(R.id.interval_root))
    }

    @After
    fun close() {
        IntervalDialog.stop()
        shadowOf(Looper.getMainLooper()).idle()
    }

    @Test
    fun typingSteppingSwitchingModesAndStopping() = with(ui) {
        numberInputText.setText("0")
        flashButton.performClick()
        assertFalse(stopButton.isEnabled)
        numberInputText.setText("1")
        assertEquals(1, intervalSlider.progress)
        increase.performClick()
        assertEquals("2", numberInputText.text.toString())
        decrease.performClick()
        bpmButton.performClick()
        assertEquals(View.GONE, timeControls.visibility)
        assertEquals("100", numberInputText.text.toString())
        numberInputText.setText("150")
        timeButton.performClick()
        assertEquals("1", numberInputText.text.toString())
        flashButton.performClick()
        assertTrue(stopButton.isEnabled)
        assertTrue(intervalSlider.isEnabled)
        assertFalse(decrease.isEnabled)
        assertTrue(increase.isEnabled)
        assertTrue(numberInputText.isEnabled)
        stopButton.performClick()
        assertTrue(intervalSlider.isEnabled)
        assertTrue(flashButton.isEnabled)
    }

    @Test
    fun liveSliderWakesLongWaitAndTypingOnlyAppliesOnDone() = with(ui) {
        val edges = java.util.concurrent.LinkedBlockingQueue<Boolean>()
        onBlink = { edges.add(it) }
        fun next() = edges.poll(2, TimeUnit.SECONDS)
        numberInputText.setText("10000")
        flashButton.performClick()
        assertEquals(true, next())
        assertEquals(false, next())
        intervalSlider.progress = 9999
        assertTrue(increase.isEnabled)
        increase.performClick()
        assertFalse(increase.isEnabled)
        decrease.performClick()
        assertEquals("9999", numberInputText.text.toString())
        numberInputText.setText("1")
        assertNull(edges.poll(120, TimeUnit.MILLISECONDS))
        numberInputText.setText("0")
        numberInputText.onEditorAction(android.view.inputmethod.EditorInfo.IME_ACTION_DONE)
        assertTrue(stopButton.isEnabled)
        assertTrue(numberInputLayout.error != null)
        numberInputText.setText("500")
        numberInputText.onEditorAction(android.view.inputmethod.EditorInfo.IME_ACTION_DONE)
        assertEquals(500, intervalSlider.progress)
        assertEquals(true, next())
        assertEquals(false, next())
        intervalSlider.progress = 10000
        edges.clear()
        assertNull(edges.poll(150, TimeUnit.MILLISECONDS))
        intervalSlider.progress = 400
        assertEquals(true, next())
        stopButton.performClick()
        assertEquals(false, next())
        assertNull(edges.poll(150, TimeUnit.MILLISECONDS))
    }

    @Test
    @LooperMode(LooperMode.Mode.PAUSED)
    fun delayedCameraErrorCannotDisableStopAfterRestart() = with(ui) {
        val firstOff = CountDownLatch(1)
        val restarted = CountDownLatch(1)
        onBlink = { on ->
            if (!on) firstOff.countDown()
            else if (firstOff.count != 0L) error("Camera unavailable")
            else restarted.countDown()
        }

        flashButton.performClick()
        assertTrue(firstOff.await(2, TimeUnit.SECONDS))
        stopButton.performClick()
        flashButton.performClick()
        // The single worker must have posted the first error before starting again.
        assertTrue(restarted.await(2, TimeUnit.SECONDS))
        assertTrue(stopButton.isEnabled)
        shadowOf(Looper.getMainLooper()).idle()

        assertTrue("Stale error disabled Stop", stopButton.isEnabled)
        assertFalse(flashButton.isEnabled)
        assertNull(numberInputLayout.error)
    }

    @Test
    fun bpmApplyChangesTheRunningPeriodWithoutRestarting() = with(ui) {
        val pulses = CountDownLatch(2)
        onBlink = { if (it) pulses.countDown() }
        bpmButton.performClick()
        assertEquals(View.GONE, decrease.visibility)
        numberInputText.setText("10")
        flashButton.performClick()
        numberInputText.setText("200")
        assertTrue(flashButton.isEnabled)
        flashButton.performClick()
        assertTrue(pulses.await(2, TimeUnit.SECONDS))
        assertTrue(stopButton.isEnabled)
        assertFalse(flashButton.isEnabled)
    }

    @Test
    fun labeledTicksAndThumbTapsMatchTheDisplayedScale() = with(ui.intervalSlider) {
        layout(0, 0, 240, 64)
        fun tap(x: Float) {
            for (action in listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP)) {
                val event = MotionEvent.obtain(0L, 10L, action, x, 24f, 0)
                dispatchTouchEvent(event)
                event.recycle()
            }
        }
        for ((index, value) in listOf(1, 10, 100, 1000, 10000).withIndex()) {
            tap(20f + 50f * index)
            assertEquals(value, progress)
        }
        progress = 501
        tap(155f)
        assertEquals(501, progress)
        progress = 9999
        tap(219f)
        assertEquals(9999, progress)
    }

    private fun touch(action: Int, time: Long, x: Float, y: Float = 20f) {
        val event = MotionEvent.obtain(0L, time, action, x, y, 0)
        ui.intervalSlider.dispatchTouchEvent(event)
        event.recycle()
    }

    @Test
    fun dragUsesAbsolutePositionAtAnySpeedWhileFlashing() = with(ui) {
        intervalSlider.layout(0, 0, 240, 64)
        flashButton.performClick()
        for (duration in listOf(400L, 20L)) {
            intervalSlider.progress = 500
            touch(MotionEvent.ACTION_DOWN, 0, 155f)
            touch(MotionEvent.ACTION_MOVE, duration, 175f)
            assertEquals("1259", numberInputText.text.toString())
            assertEquals(root.context.getString(R.string.interval_live, 1259), dragHint.text.toString())
            touch(MotionEvent.ACTION_MOVE, duration + 10, 120f)
            assertEquals(100, intervalSlider.progress)
            touch(MotionEvent.ACTION_UP, duration + 20, 175f)
            assertEquals(1259, intervalSlider.progress)
            assertTrue(stopButton.isEnabled)
        }
        stopButton.performClick()
        assertFalse(stopButton.isEnabled)
    }

    @Test
    fun handleMovesEvenWhenTheRoundedMillisecondDoesNotChange() = with(ui.intervalSlider) {
        layout(0, 0, 240, 64)
        val canvas = object : android.graphics.Canvas() {
            var handleX = Float.NaN
            override fun drawCircle(cx: Float, cy: Float, radius: Float, paint: android.graphics.Paint) {
                if (radius == 13f) handleX = cx
            }
        }
        progress = 1
        touch(MotionEvent.ACTION_DOWN, 0, 20f)
        touch(MotionEvent.ACTION_MOVE, 15, 25f)
        assertEquals(1, progress)
        draw(canvas)
        assertEquals(25f, canvas.handleX, 0.01f)
        touch(MotionEvent.ACTION_UP, 30, 28f)
        draw(canvas)
        assertEquals(28f, canvas.handleX, 0.01f)
        ui.increase.performClick()
        draw(canvas)
        assertEquals(35.05f, canvas.handleX, 0.01f)
        ui.decrease.performClick()
        draw(canvas)
        assertEquals(20f, canvas.handleX, 0.01f)
    }

    @Test
    fun tapsOnLabelsTolerateJitterButDragsOnTheRailDoNotSnap() = with(ui.intervalSlider) {
        layout(0, 0, 240, 64)
        touch(MotionEvent.ACTION_DOWN, 0, 171f, 55f)
        touch(MotionEvent.ACTION_MOVE, 8, 173f, 55f)
        touch(MotionEvent.ACTION_UP, 16, 175f, 55f)
        assertEquals(1000, progress)
        touch(MotionEvent.ACTION_DOWN, 30, 45f)
        touch(MotionEvent.ACTION_MOVE, 40, 175f)
        assertEquals(1259, progress)
        touch(MotionEvent.ACTION_CANCEL, 50, 120f)
        assertFalse(isPressed)
        assertEquals(1259, progress)
    }

    @Test
    fun offCenterGrabTracksSmallMovesAndClampsAtBothEnds() = with(ui.intervalSlider) {
        layout(0, 0, 240, 64)
        progress = 100
        touch(MotionEvent.ACTION_DOWN, 0, 125f)
        touch(MotionEvent.ACTION_MOVE, 10, 121f)
        assertEquals(105, progress)
        touch(MotionEvent.ACTION_MOVE, 20, 260f)
        assertEquals(10000, progress)
        touch(MotionEvent.ACTION_MOVE, 30, -10f)
        assertEquals(1, progress)
        touch(MotionEvent.ACTION_UP, 40, 170f)
        assertEquals(1000, progress)
    }
}
