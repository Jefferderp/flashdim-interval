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

package com.cyb3rko.flashdim


import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

// All control calls come from the dialog. Never lock around camera I/O.
internal class IntervalHandler(private val onBlink: (Boolean) -> Unit) : AutoCloseable {
    private val worker = Executors.newSingleThreadExecutor()
    private var current: Run? = null

    private class Run(@Volatile var period: Int) {
        private val changed = Object()

        fun update(ms: Int) = synchronized(changed) {
            period = ms
            changed.notifyAll()
        }

        // Both deadlines are relative to the last leading edge. Continuous edits
        // cannot reset the clock, queue extra pulses, or extend ON past 50 ms.
        fun awaitEdge(start: Long, lit: Boolean) = synchronized(changed) {
            while (period != 0) {
                val duration = if (lit) onTimeNanos(period) else TimeUnit.MILLISECONDS.toNanos(period.toLong())
                val remaining = duration - (System.nanoTime() - start)
                if (remaining <= 0) break
                TimeUnit.NANOSECONDS.timedWait(changed, remaining)
            }
        }
    }

    fun start(periodMs: Int, onError: (Exception) -> Unit) {
        require(periodMs > 0)
        stop()
        val run = Run(periodMs)
        current = run
        worker.execute {
            try {
                while (run.period != 0) {
                    val start = System.nanoTime()
                    try {
                        onBlink(true)
                        run.awaitEdge(start, lit = true)
                    } finally {
                        onBlink(false)
                    }
                    run.awaitEdge(start, lit = false)
                }
            } catch (error: Exception) {
                onError(error)
            }
        }
    }

    fun update(periodMs: Int) {
        require(periodMs > 0)
        current?.update(periodMs)
    }

    fun stop() {
        current?.update(0)
        current = null
    }

    override fun close() {
        stop()
        worker.shutdown()
    }

    companion object {
        fun onTimeNanos(periodMs: Int) = minOf(50_000_000L, periodMs * 500_000L)
    }
}
