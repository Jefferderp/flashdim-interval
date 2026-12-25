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
        assertFalse(intervalSlider.isEnabled)
        stopButton.performClick()
        assertTrue(intervalSlider.isEnabled)
        assertTrue(flashButton.isEnabled)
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
    fun slowDragIsRelativeAndQuickDragTravelsFurther() = with(ui) {
        fun drag(ms: Long): Int {
            numberInputText.setText("500")
            fun send(action: Int, time: Long, x: Float) {
                val event = MotionEvent.obtain(0L, time, action, x, 20f, 0)
                intervalSlider.dispatchTouchEvent(event)
                event.recycle()
            }
            send(MotionEvent.ACTION_DOWN, 0, 60f)
            send(MotionEvent.ACTION_MOVE, ms, 80f)
            send(MotionEvent.ACTION_UP, ms + 10, 80f)
            return numberInputText.text.toString().toInt()
        }
        assertEquals(505, drag(400))
        assertTrue(drag(20) > 600)
    }
}
