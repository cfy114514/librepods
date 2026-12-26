package me.kavishdevar.librepods.core.utils

import kotlin.math.abs
import me.kavishdevar.librepods.core.data.apple.AppleMotionReport
import me.kavishdevar.librepods.core.data.apple.HeadGestures

/** One run of alternating, dominant angular velocities. Slow call streams can
 * switch sign on every sample without ever reporting the intervening rest.
 * Require adjacent samples in the same direction on faster streams so that
 * individual sensor spikes cannot answer or decline a call. */
internal class HeadGesturePattern(
    private val allowed: HeadGestures = HeadGestures.Both,
    private val feedback: (vertical: Boolean, speed: Float) -> Unit = { _, _ -> }
) {
    private var epoch = 0L
    private var lastSample = -1L
    private var firstSample = false
    private var previousSpeed = 0f
    private var previousVertical = false
    private var count = 0
    private var vertical = false
    private var peak = 0f
    private var peakTime = 0L
    private var lastFeedback = -FEEDBACK_INTERVAL_MS
    private var feedbackAxis: Boolean? = null

    private fun reset() {
        count = 0
        lastSample = -1
        previousSpeed = 0f
        firstSample = false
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
        val dense = lastSample >= 0 && now - lastSample < MIN_HALF_CYCLE_MS
        // Only the second timestamp tells us whether the first peak needed corroboration.
        if (firstSample && !dense && previousSpeed != 0f) {
            recordPeak(lastSample, previousVertical, previousSpeed)
        }
        firstSample = lastSample < 0
        lastSample = now

        val isVertical = abs(pitch) > abs(yaw)
        val speed = if (isVertical) pitch else yaw
        val cross = if (isVertical) yaw else pitch
        if (abs(speed) < PEAK_VELOCITY) {
            previousSpeed = 0f
            feedbackAxis = null
            return null
        }
        if (abs(speed) <= abs(cross) * DOMINANCE || !allowed.allows(isVertical)) {
            count = 0
            previousSpeed = 0f
            feedbackAxis = null
            return null
        }
        val supported = previousVertical == isVertical && previousSpeed * speed > 0f
        previousSpeed = speed
        previousVertical = isVertical
        if (firstSample || (dense && !supported)) return null
        return recordPeak(now, isVertical, speed)
    }

    private fun recordPeak(now: Long, isVertical: Boolean, speed: Float): Boolean? {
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
