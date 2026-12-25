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

        fun setRunning(running: Boolean) = with(ui) {
            stopButton.isEnabled = running
            flashButton.isEnabled = !running
            timeButton.isEnabled = !running
            bpmButton.isEnabled = !running
            numberInputLayout.isEnabled = !running
            intervalSlider.isEnabled = !running
            decrease.isEnabled = !running && intervalSlider.progress > intervalSlider.min
            increase.isEnabled = !running && intervalSlider.progress < intervalSlider.max
        }

        val handler = IntervalHandler(onBlink)
        var activeRun: Any? = null
        with(ui) {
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
                numberInputLayout.setHint(
                    if (isTime) R.string.dialog_interval_input_hint1 else R.string.dialog_interval_input_hint2
                )
                numberInputLayout.suffixText = if (isTime) "ms" else null
                showValue(if (isTime) time else bpm)
            }

            timeButton.setOnClickListener { switchTo(IntervalMode.TIME) }
            bpmButton.setOnClickListener { switchTo(IntervalMode.BPM) }
            intervalSlider.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(bar: SeekBar, value: Int, fromUser: Boolean) {
                    bar.stateDescription = context.getString(R.string.interval_value, value)
                    decrease.isEnabled = value > bar.min
                    increase.isEnabled = value < bar.max
                    if (mode == IntervalMode.TIME && numberInputText.text.toString().toIntOrNull() != value) {
                        showValue(value.toString())
                    }
                }

                override fun onStartTrackingTouch(bar: SeekBar) = Unit
                override fun onStopTrackingTouch(bar: SeekBar) = Unit
            })
            numberInputText.doAfterTextChanged { text ->
                numberInputLayout.error = null
                if (mode == IntervalMode.TIME) {
                    mode.period(text.toString())?.let { intervalSlider.progress = it }
                }
            }
            intervalSlider.progress = time.toInt()
            decrease.setOnClickListener { intervalSlider.incrementProgressBy(-1) }
            increase.setOnClickListener { intervalSlider.incrementProgressBy(1) }
            flashButton.setOnClickListener {
                val period = mode.period(numberInputText.text.toString())
                if (period == null) {
                    numberInputLayout.error = context.getString(R.string.dialog_interval_error)
                    return@setOnClickListener
                }
                numberInputLayout.error = null
                setRunning(true)
                val run = Any()
                activeRun = run
                handler.start(period) {
                    root.post {
                        if (activeRun !== run || !root.isAttachedToWindow) return@post
                        activeRun = null
                        setRunning(false)
                        numberInputLayout.error = context.getString(R.string.interval_unavailable)
                    }
                }
            }
            stopButton.setOnClickListener {
                activeRun = null
                handler.stop()
                setRunning(false)
            }
            seizureWarning.text = context.getText(R.string.dialog_interval_seizure_warning)
        }

        dialog = MaterialAlertDialogBuilder(
            context,
            MaterialR.style.ThemeOverlay_Material3_MaterialAlertDialog_Centered
        )
            .setIcon(android.R.drawable.stat_notify_sync)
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
