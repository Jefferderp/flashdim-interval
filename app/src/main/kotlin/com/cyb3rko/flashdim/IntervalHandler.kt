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
import java.util.concurrent.Future
import java.util.concurrent.TimeUnit

// FlashDim Interval: serialize both edges off the UI thread, even on rapid restart.
internal class IntervalHandler(
    private val onBlink: (Boolean) -> Unit,
    private val onError: (Exception) -> Unit
) : AutoCloseable {
    private val worker = Executors.newSingleThreadExecutor()
    private var task: Future<*>? = null

    fun start(periodMs: Int) {
        require(periodMs > 0)
        stop()
        task = worker.submit {
            val period = TimeUnit.MILLISECONDS.toNanos(periodMs.toLong())
            val onTime = onTimeNanos(periodMs)
            try {
                while (!Thread.currentThread().isInterrupted) {
                    // Start fresh if a slow camera missed the deadline. Never queue catch-up flashes.
                    val start = System.nanoTime()
                    try {
                        onBlink(true)
                        TimeUnit.NANOSECONDS.sleep(onTime - (System.nanoTime() - start))
                    } finally {
                        onBlink(false)
                    }
                    TimeUnit.NANOSECONDS.sleep(period - (System.nanoTime() - start))
                }
            } catch (_: InterruptedException) {
                // Stop, dismiss, or restart.
            } catch (error: Exception) {
                onError(error)
            }
        }
    }

    fun stop() {
        task?.cancel(true)
        task = null
    }

    override fun close() {
        stop()
        worker.shutdown()
    }

    companion object {
        fun onTimeNanos(periodMs: Int) = minOf(50_000_000L, periodMs * 500_000L)
    }
}
