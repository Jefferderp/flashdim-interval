/*
 * Copyright (c) 2022-2024 Cyb3rKo
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 * http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package com.cyb3rko.flashdim.modals

import android.view.WindowInsets
import android.view.inputmethod.EditorInfo
import android.widget.SeekBar
import androidx.appcompat.app.AlertDialog
import androidx.core.view.isVisible
import androidx.core.widget.doAfterTextChanged
import androidx.fragment.app.FragmentActivity
import com.cyb3rko.flashdim.IntervalHandler
import com.cyb3rko.flashdim.IntervalMode
import com.cyb3rko.flashdim.R
import com.cyb3rko.flashdim.databinding.DialogIntervalBinding
import com.google.android.material.R as MaterialR
import com.google.android.material.dialog.MaterialAlertDialogBuilder

// FlashDim Interval: each dialog owns its state and flasher.
internal object IntervalDialog {
    private var dialog: AlertDialog? = null

    fun show(context: FragmentActivity, onBlink: (Boolean) -> Unit) {
        stop()
        val ui = DialogIntervalBinding.inflate(context.layoutInflater)
        var mode = IntervalMode.TIME
        var time = ui.numberInputText.text.toString()
        var bpm = "100"

        val handler = IntervalHandler(onBlink)
        var activeRun: Any? = null
        var appliedPeriod = 0
        with(ui) {
            fun refreshActions() {
                val running = activeRun != null
                val pending = running && mode.period(numberInputText.text.toString()) != appliedPeriod
                dragHint.text = if (running) {
                    context.getString(R.string.interval_live, appliedPeriod)
                } else {
                    context.getString(R.string.interval_drag_hint)
                }
                stopButton.isEnabled = running
                flashButton.isEnabled = !running || pending
                flashButton.setText(when {
                    pending -> R.string.interval_apply
                    running -> R.string.interval_running
                    else -> R.string.dialog_interval_button1
                })
                timeButton.isEnabled = !running || mode == IntervalMode.TIME
                bpmButton.isEnabled = !running || mode == IntervalMode.BPM
            }

            fun applyPeriod(value: Int) {
                appliedPeriod = value
                handler.update(value)
            }

            fun showValue(value: String) {
                numberInputText.setText(value)
                numberInputText.setSelection(numberInputText.length())
            }

            fun switchTo(next: IntervalMode) {
                if (next == mode) return
                val input = numberInputText.text.toString()
                if (mode == IntervalMode.TIME) time = input else bpm = input
                mode = next
                val isTime = mode == IntervalMode.TIME
                timeControls.isVisible = isTime
                decrease.isVisible = isTime
                increase.isVisible = isTime
                numberInputLayout.setHint(
                    if (isTime) R.string.interval_short_hint else R.string.dialog_interval_input_hint2
                )
                showValue(if (isTime) time else bpm)
            }

            timeButton.setOnClickListener { switchTo(IntervalMode.TIME) }
            bpmButton.setOnClickListener { switchTo(IntervalMode.BPM) }
            intervalSlider.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(bar: SeekBar, value: Int, fromUser: Boolean) {
                    bar.stateDescription = context.getString(R.string.interval_value, value)
                    decrease.isEnabled = value > bar.min
                    increase.isEnabled = value < bar.max
                    if (activeRun != null && mode == IntervalMode.TIME) applyPeriod(value)
                    if (mode == IntervalMode.TIME && numberInputText.text.toString().toIntOrNull() != value) {
                        showValue(value.toString())
                    } else if (activeRun != null) {
                        refreshActions()
                    }
                }

                override fun onStartTrackingTouch(bar: SeekBar) = Unit
                override fun onStopTrackingTouch(bar: SeekBar) = Unit
            })
            numberInputText.doAfterTextChanged { text ->
                numberInputLayout.error = null
                // Do not flash at the intermediate digits of a longer number.
                if (activeRun != null) {
                    refreshActions()
                } else if (mode == IntervalMode.TIME) {
                    mode.period(text.toString())?.let { intervalSlider.progress = it }
                }
            }
            intervalSlider.progress = time.toInt()
            decrease.setOnClickListener { intervalSlider.incrementProgressBy(-1) }
            increase.setOnClickListener { intervalSlider.incrementProgressBy(1) }
            fun commit(start: Boolean): Boolean {
                val period = mode.period(numberInputText.text.toString())
                if (period == null) {
                    numberInputLayout.error = context.getString(R.string.dialog_interval_error)
                    return false
                }
                numberInputLayout.error = null
                numberInputText.clearFocus()
                root.windowInsetsController?.hide(WindowInsets.Type.ime())
                if (activeRun != null) {
                    if (mode == IntervalMode.TIME) intervalSlider.progress = period
                    if (mode == IntervalMode.BPM) {
                        applyPeriod(period)
                        refreshActions()
                    }
                    return true
                }
                if (!start) return true
                appliedPeriod = period
                val run = Any()
                activeRun = run
                refreshActions()
                handler.start(period) {
                    root.post {
                        if (activeRun !== run || !root.isAttachedToWindow) return@post
                        activeRun = null
                        if (mode == IntervalMode.TIME) showValue(appliedPeriod.toString())
                        refreshActions()
                        numberInputLayout.error = context.getString(R.string.interval_unavailable)
                    }
                }
                return true
            }
            numberInputText.setHorizontallyScrolling(false)
            numberInputText.imeOptions = EditorInfo.IME_ACTION_DONE
            numberInputText.setOnEditorActionListener { _, action, _ ->
                if (action == EditorInfo.IME_ACTION_DONE) commit(start = false) else false
            }
            flashButton.setOnClickListener { commit(start = true) }
            stopButton.setOnClickListener {
                activeRun = null
                handler.stop()
                if (mode == IntervalMode.TIME) {
                    mode.period(numberInputText.text.toString())?.let { intervalSlider.progress = it }
                }
                refreshActions()
            }
            seizureWarning.text = context.getText(R.string.dialog_interval_seizure_warning)
        }

        dialog = MaterialAlertDialogBuilder(
            context,
            MaterialR.style.ThemeOverlay_Material3_MaterialAlertDialog_Centered
        )
            .setTitle(R.string.dialog_interval_title)
            .setView(ui.root)
            .setOnDismissListener {
                activeRun = null
                handler.close()
                if (dialog === it) dialog = null
            }
            .show()
    }

    fun stop() {
        dialog?.dismiss()
        dialog = null
    }
}
