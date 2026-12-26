package me.kavishdevar.librepods.core.utils

import kotlin.math.abs
import me.kavishdevar.librepods.core.data.apple.AppleMotionReport
import me.kavishdevar.librepods.core.data.apple.HeadGestures

/** One run of alternating, dominant angular velocities. Slow call streams can
 * switch sign on every sample without ever reporting the intervening rest.
 * Count the new lobe on arrival, retaining only its strongest sample. */
internal class HeadGesturePattern(
    private val allowed: HeadGestures = HeadGestures.Both,
    private val feedback: (vertical: Boolean, speed: Float) -> Unit = { _, _ -> }
) {
    private var epoch = 0L
    private var lastSample = -1L
    private var count = 0
    private var vertical = false
    private var peak = 0f
    private var peakTime = 0L
    private var lastFeedback = -FEEDBACK_INTERVAL_MS
    private var feedbackAxis: Boolean? = null

    private fun reset() {
        count = 0
        lastSample = -1
        lastFeedback = -FEEDBACK_INTERVAL_MS
        feedbackAxis = null
    }

    /** True is a nod. False is a shake. Uncertain or incomplete motion is silent. */
    fun accept(report: AppleMotionReport?): Boolean? {
        if (report == null || report.dropped || !allowed.enabled) {
            reset()
            return null
        }
        val q = report.quaternion
        val rate = report.rotationRate
        if (q.size != 4 || rate.size != 3 || !q[0].isFinite() || !q[1].isFinite() ||
            !q[2].isFinite() || !q[3].isFinite() ||
            (q[0] == 0f && q[1] == 0f && q[2] == 0f && q[3] == 1f)) {
            reset()
            return null
        }
        val pitch = rate[2]
        val yaw = rate[0] * .78f + rate[1] * .62f
        if (!pitch.isFinite() || !yaw.isFinite()) {
            reset()
            return null
        }

        val now = (report.sensorTimestampUs / 1_000uL).toLong()
        if (report.continuity != epoch || now < lastSample || now - lastSample > MAX_HALF_CYCLE_MS) reset()
        epoch = report.continuity
        if (now == lastSample) return null
        lastSample = now

        val isVertical = abs(pitch) > abs(yaw)
        val speed = if (isVertical) pitch else yaw
        val cross = if (isVertical) yaw else pitch
        if (abs(speed) < PEAK_VELOCITY) {
            feedbackAxis = null
            return null
        }
        if (abs(speed) <= abs(cross) * DOMINANCE || !allowed.allows(isVertical)) {
            count = 0
            feedbackAxis = null
            return null
        }
        if (abs(speed) > FEEDBACK_VELOCITY) {
            if (feedbackAxis != isVertical && now - lastFeedback >= FEEDBACK_INTERVAL_MS) {
                feedback(isVertical, speed)
                lastFeedback = now
            }
            feedbackAxis = isVertical
        } else {
            feedbackAxis = null
        }

        val interval = now - peakTime
        if (count == 0 || vertical != isVertical || interval > MAX_HALF_CYCLE_MS) {
            count = 1
        } else if ((peak > 0f) == (speed > 0f)) {
            if (abs(speed) <= abs(peak)) return null
        } else {
            // An implausibly rapid reversal breaks the sequence. Ignoring it would
            // let a much faster vibration accumulate a gesture over several cycles.
            count = if (interval < MIN_HALF_CYCLE_MS) 1 else count + 1
        }
        peak = speed
        peakTime = now
        vertical = isVertical
        if (count < REQUIRED_PEAKS) return null
        count = 0
        return vertical
    }

    private companion object {
        const val PEAK_VELOCITY = .85f
        const val FEEDBACK_VELOCITY = 1.2f
        const val DOMINANCE = 1.35f
        const val MIN_HALF_CYCLE_MS = 80L
        const val MAX_HALF_CYCLE_MS = 600L
        const val FEEDBACK_INTERVAL_MS = 200L
        const val REQUIRED_PEAKS = 4
    }
}
