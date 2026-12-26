package me.kavishdevar.librepods.presentation.screens.apple

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.setValue
import kotlin.math.abs
import me.kavishdevar.librepods.core.data.apple.AppleMotionReport

/** A UI-thread ring. Drawing observes the sample counter, so each new point
 * only invalidates the graph. The legend can read the latest values less often. */
internal class MotionHistory {
    companion object {
        const val CAPACITY = 100
        private const val GAP_US = 1_000_000uL
    }

    private val yaw = FloatArray(CAPACITY)
    private val pitch = FloatArray(CAPACITY)
    private var maxIndex = 0
    private var next = 0
    private var continuity = 0L
    private var timestamp = 0uL
    var revision by mutableLongStateOf(0L)
        private set
    var size = 0
        private set
    val limit: Float get() = if (size == 0) 3.5f else maxOf(2.5f, magnitude(maxIndex) * 1.2f)

    private fun magnitude(i: Int) = maxOf(abs(yaw[i]), abs(pitch[i]))
    private fun slot(i: Int): Int {
        require(i in 0 until size)
        val pos = if (size < CAPACITY) i else i + next
        return if (pos >= CAPACITY) pos - CAPACITY else pos
    }

    fun yawAt(i: Int) = yaw[slot(i)]
    fun pitchAt(i: Int) = pitch[slot(i)]

    private fun clear() {
        if (size == 0) return
        next = 0
        size = 0
        maxIndex = 0
        revision++
    }

    fun accept(report: AppleMotionReport?) {
        if (report == null || report.dropped) return clear()
        val now = report.sensorTimestampUs
        if (report.continuity != continuity || now < timestamp || now - timestamp > GAP_US) clear()
        if (!report.hasOrientation) return
        val x = report.yawRate
        val y = report.pitchRate
        if (!x.isFinite() || !y.isFinite()) return clear()
        timestamp = now
        continuity = report.continuity
        push(x, y)
    }

    internal fun push(yawRate: Float, pitchRate: Float) {
        val i = next
        yaw[i] = yawRate
        pitch[i] = pitchRate
        if (i == maxIndex && size == CAPACITY) {
            // Only rescan when the old maximum actually leaves the window.
            for (j in 0 until CAPACITY) if (magnitude(j) > magnitude(maxIndex)) maxIndex = j
        } else if (magnitude(i) >= magnitude(maxIndex)) {
            maxIndex = i
        }
        next = if (i + 1 == CAPACITY) 0 else i + 1
        if (size < CAPACITY) size++
        revision++
    }
}
