/*
    LibrePods - AirPods liberated from Apple’s ecosystem
    Copyright (C) 2025 LibrePods contributors

    This program is free software: you can redistribute it and/or modify
    it under the terms of the GNU General Public License as published by
    the Free Software Foundation, either version 3 of the License, or
    any later version.

    This program is distributed in the hope that it will be useful,
    but WITHOUT ANY WARRANTY; without even the implied warranty of
    MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
    GNU General Public License for more details.

    You should have received a copy of the GNU General Public License
    along with this program.  If not, see <https://www.gnu.org/licenses/>.
*/

package me.kavishdevar.librepods.core.utils

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import me.kavishdevar.librepods.core.data.apple.AppleMotionReport
import me.kavishdevar.librepods.core.data.apple.HeadGestures

internal class GestureDetector(
    private val worker: CoroutineDispatcher = Dispatchers.Default,
    private val main: CoroutineDispatcher = Dispatchers.Main,
    private val directional: (Boolean, Double) -> Unit = { vertical, speed ->
        GestureFeedback.playDirectional(vertical, speed)
    },
    private val confirmation: (Boolean) -> Unit = { GestureFeedback.playConfirmation(it) }
) {
    private var processingJob: Job? = null

    @Synchronized fun startDetection(
        motionReports: StateFlow<AppleMotionReport?>,
        callback: (Boolean) -> Boolean,
        allowed: HeadGestures = HeadGestures.Both
    ): Boolean {
        if (processingJob != null || !allowed.enabled) return false

        // Do not count the preview's last sample toward a newly ringing call.
        val previous = motionReports.value
        val job = CoroutineScope(worker).launch(start = CoroutineStart.LAZY) {
            val owner = coroutineContext.job
            val pattern = HeadGesturePattern(allowed) { vertical, speed ->
                launch(main) {
                    if (isCurrent(owner)) directional(vertical, speed * 512.0)
                }
            }
            motionReports.collect { report ->
                if (report != null && report === previous) return@collect
                val result = pattern.accept(report) ?: return@collect
                withContext(main) {
                    synchronized(this@GestureDetector) {
                        if (processingJob !== owner) return@withContext
                        processingJob = null
                    }
                    // A call can stop ringing before Android handles the action.
                    if (callback(result)) confirmation(result)
                }
                owner.cancel()
            }
        }
        processingJob = job
        job.start()
        return true
    }

    @Synchronized private fun isCurrent(job: Job) = processingJob === job

    @Synchronized fun stopDetection() {
        val active = processingJob ?: return
        processingJob = null
        active.cancel()
    }
}
