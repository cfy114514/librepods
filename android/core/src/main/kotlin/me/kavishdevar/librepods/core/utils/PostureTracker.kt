package me.kavishdevar.librepods.core.utils

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import me.kavishdevar.librepods.core.data.apple.AppleMotionReport
import me.kavishdevar.librepods.core.data.headtracking.NeckPosture
import kotlin.math.atan2
import kotlin.math.sqrt

enum class PostureHint { WAITING, CALIBRATE, MONITORING, CHECK_ANGLE }

/** A relative angle cue for the current preview. Never treat a nod or a gap as a sustained tilt. */
class PostureTracker(private val elapsedMs: () -> Long = { System.nanoTime() / 1_000_000 }) {
    private companion object {
        const val MAX_SAMPLE_GAP_MS = 1_000L
        const val HOLD_MS = 5_000L
        val EMPTY = NeckPosture(0f, 0f, 0f, false)
    }

    private var neutralPitchDeg: Float? = null
    private var lastReadingMs: Long? = null
    private var tiltedSinceMs: Long? = null
    private val _neckPosture = MutableStateFlow(EMPTY)
    val neckPosture = _neckPosture.asStateFlow()
    private val _hint = MutableStateFlow(PostureHint.WAITING)
    val hint = _hint.asStateFlow()

    @Synchronized fun reset() {
        neutralPitchDeg = null
        forgetReading()
    }

    @Synchronized internal fun forgetReading() {
        tiltedSinceMs = null
        lastReadingMs = null
        _hint.value = PostureHint.WAITING
        _neckPosture.value = EMPTY
    }

    private fun fresh(now: Long) = lastReadingMs?.let { now - it in 0L..MAX_SAMPLE_GAP_MS } == true

    @Synchronized fun calibrateUpright(): Boolean {
        if (!fresh(elapsedMs())) {
            forgetReading()
            return false
        }
        val current = _neckPosture.value
        neutralPitchDeg = current.absolutePitchDeg
        tiltedSinceMs = null
        _neckPosture.value = current.copy(neckFlexionDeg = 0f, isSlouching = false)
        _hint.value = PostureHint.MONITORING
        return true
    }

    @Synchronized fun evaluatePosture(report: AppleMotionReport, slouchThresholdDeg: Int = 20) {
        val gravity = report.filteredAcceleration
        if (report.dropped || gravity.size != 3) return forgetReading()
        val (gx, gy, gz) = gravity
        // Ignore missing gravity and large movement during calibration.
        if (gx * gx + gy * gy + gz * gz !in 0.49f..1.69f) return forgetReading()
        val gDown = gx * 0.71f + gy * 0.70f
        val gSide = -gx * 0.70f + gy * 0.71f
        val pitch = atan2(gz, sqrt(gDown * gDown + gSide * gSide)) * (180f / Math.PI.toFloat())
        val roll = atan2(gSide, gDown) * (180f / Math.PI.toFloat())

        val now = elapsedMs()
        if (!fresh(now)) tiltedSinceMs = null
        lastReadingMs = now
        val baseline = neutralPitchDeg
        val flexion = if (baseline != null) pitch - baseline else 0f
        val tilted = baseline != null && flexion > slouchThresholdDeg.coerceIn(1, 90)
        tiltedSinceMs = if (tilted) tiltedSinceMs ?: now else null
        _neckPosture.value = NeckPosture(pitch, roll, flexion, tilted)
        _hint.value = when {
            baseline == null -> PostureHint.CALIBRATE
            tiltedSinceMs?.let { now - it >= HOLD_MS } == true -> PostureHint.CHECK_ANGLE
            else -> PostureHint.MONITORING
        }
    }
}
