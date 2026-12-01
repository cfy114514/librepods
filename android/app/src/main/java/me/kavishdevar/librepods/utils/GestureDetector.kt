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

package me.kavishdevar.librepods.utils

import java.io.Closeable
import me.kavishdevar.librepods.services.HeadTrackingSession
import android.os.Build
import android.os.SystemClock
import android.util.Log
import androidx.annotation.RequiresApi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import me.kavishdevar.librepods.services.AirPodsService
import me.kavishdevar.librepods.BuildConfig
import kotlin.math.abs

class GestureDetector(
    private val airPodsService: AirPodsService
) {
    companion object {
        private const val TAG = "GestureDetector"

        private const val IMMEDIATE_FEEDBACK_THRESHOLD = 600
        private const val MAX_VALID_ORIENTATION_VALUE = 6000
    }

    private val audioResource = lazy { GestureFeedback(airPodsService.applicationContext) }
    private val audio get() = audioResource.value
    private data class DirectionalFeedback(val vertical: Boolean, val value: Double)
    private var feedbackSession: ConflatedCallbackSession<DirectionalFeedback>? = null
    private var activeSessionToken: Any? = null
    private var headTrackingLease: Closeable? = null
    private var released = false

    private val motion by lazy { NativeGesture() }
    private var previousHorizontal = 0.0
    private var previousVertical = 0.0
    private var warmupSamples = 0

    private var detectionTasks: Channel<Pair<Long, () -> Unit>>? = null
    private var detectionSchedule: SampleDetectionSchedule? = null
    private var resultPending = false
    private var detectionStoppedCallback: (() -> Unit)? = null

    private inline fun inSession(token: Any, action: () -> Unit) {
        synchronized(this) { if (activeSessionToken === token) action() }
    }

    fun startDetection(onGestureDetected: (Boolean) -> Unit): Closeable? {
        return startDetection({}, onGestureDetected)
    }

    @Synchronized
    fun startDetection(onStopped: () -> Unit, onGestureDetected: (Boolean) -> Unit): Closeable? {
        if (activeSessionToken != null || released) return null
        val lease = airPodsService.acquireHeadTracking(HeadTrackingSession.Consumer.GESTURE) ?: return null
        headTrackingLease = lease
        Log.d(TAG, "Starting gesture detection...")
        detectionStoppedCallback = onStopped
        val sessionToken = Any()
        activeSessionToken = sessionToken
        try {
            audioResource.value // Load sounds only when head gestures are actually used.
            val session = ConflatedCallbackSession<DirectionalFeedback>(Dispatchers.Main) { feedback ->
                inSession(sessionToken) { audio.playDirectional(feedback.vertical, feedback.value) }
            }
            feedbackSession = session

            clearData()

            resultPending = false
            val tasks = Channel<Pair<Long, () -> Unit>>(Channel.CONFLATED)
            detectionTasks = tasks
            // One worker waits between bursts; continuous samples do not create per-check jobs.
            session.scope.launch(Dispatchers.Default) {
                for ((milliseconds, action) in tasks) {
                    delay(milliseconds)
                    inSession(sessionToken, action)
                }
            }
            detectionSchedule = SampleDetectionSchedule(50,
                schedule = { milliseconds, action ->
                    check(tasks.trySend(milliseconds to action).isSuccess)
                    val cancel: () -> Unit = { tasks.cancel() }
                    cancel
                }, consume = {
                    val gesture = detectGestures()
                    if (gesture != null && !resultPending) {
                        resultPending = true
                        session.scope.launch(Dispatchers.Main) {
                            inSession(sessionToken) {
                                try {
                                    audio.playConfirmation(gesture)
                                    onGestureDetected(gesture)
                                } catch (error: Exception) { Log.w(TAG, "Head gesture action failed", error) }
                                finally { if (activeSessionToken === sessionToken) stopDetection() }
                            }
                        }
                    }
                })
            return Closeable { inSession(sessionToken) { stopDetection() } }
        } catch (error: Exception) {
            stopDetection()
            Log.w(TAG, "Could not start gesture detection", error)
            return null
        }
    }
    @Synchronized
    fun stopDetection() {
        if (activeSessionToken == null) return
        val stopped = detectionStoppedCallback
        detectionStoppedCallback = null

        Log.d(TAG, "Stopping gesture detection")
        activeSessionToken = null
        detectionSchedule?.close()
        detectionSchedule = null
        detectionTasks?.cancel()
        detectionTasks = null
        resultPending = false
        feedbackSession?.close()
        feedbackSession = null
        if (audioResource.isInitialized()) audio.stopDirectional()

        headTrackingLease?.close()
        headTrackingLease = null

        try { stopped?.invoke() }
        catch (error: Exception) { Log.w(TAG, "Head gesture stop callback failed", error) }
    }

    @Synchronized
    fun release() {
        if (released) return
        released = true
        stopDetection()
        if (audioResource.isInitialized()) audio.release()
    }

    @RequiresApi(Build.VERSION_CODES.R)
    @Synchronized
    fun processHeadOrientation(horizontal: Int, vertical: Int) {
        if (activeSessionToken == null) return

        if (abs(horizontal) > MAX_VALID_ORIENTATION_VALUE || abs(vertical) > MAX_VALID_ORIENTATION_VALUE) {
            if (BuildConfig.DEBUG) Log.d(TAG, "Ignoring likely calibration data: h=$horizontal, v=$vertical")
            return
        }

        val horizontalDelta = horizontal - previousHorizontal
        val verticalDelta = vertical - previousVertical

        val dominantVertical = abs(verticalDelta) >= abs(horizontalDelta)
        val delta = if (dominantVertical) verticalDelta else horizontalDelta
        if (abs(delta) > IMMEDIATE_FEEDBACK_THRESHOLD) {
            feedbackSession?.offer(DirectionalFeedback(dominantVertical, delta))
            if (BuildConfig.DEBUG) Log.d(TAG, "Significant ${if (dominantVertical) "VERTICAL" else "HORIZONTAL"} movement: $delta")
        }

        previousHorizontal = horizontal.toDouble()
        previousVertical = vertical.toDouble()
        if (warmupSamples < 4) warmupSamples++
        val horizontalTime = if (warmupSamples == 4) SystemClock.elapsedRealtime() else 0L
        val verticalTime = if (warmupSamples == 4) SystemClock.elapsedRealtime() else 0L
        motion.update(horizontal, vertical, horizontalTime, verticalTime)
        if (!resultPending) detectionSchedule?.offer()
    }

    @Synchronized
    private fun detectGestures(): Boolean? {
        val gesture = motion.recognize()
        val scores = motion.scores
        val required = scores[1].toInt()
        if (BuildConfig.DEBUG) {
            if (!scores[0].isNaN()) Log.d(TAG, "Average movement interval: ${scores[0]} ms")
            Log.d(TAG, "Current required extremes: $required")
            if (!scores[2].isNaN()) Log.d(TAG, "Vertical motion confidence: ${scores[2]} (need 0.7)")
            if (!scores[3].isNaN()) Log.d(TAG, "Horizontal motion confidence: ${scores[3]} (need 0.7)")
        }
        if (gesture < 0) return null
        val vertical = gesture == 1
        val confidence = scores[if (vertical) 2 else 3]
        Log.d(TAG, "\"${if (vertical) "Yes" else "No"}\" Gesture Detected (confidence: $confidence, extremes: $required/$required)")
        return vertical
    }

    @Synchronized
    private fun clearData() {
        motion.clear()
        previousHorizontal = 0.0
        previousVertical = 0.0
        warmupSamples = 0
    }
}
