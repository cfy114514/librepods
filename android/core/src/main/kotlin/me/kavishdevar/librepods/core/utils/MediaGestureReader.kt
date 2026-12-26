package me.kavishdevar.librepods.core.utils

import kotlin.math.abs
import me.kavishdevar.librepods.core.data.StemAction
import me.kavishdevar.librepods.core.data.apple.AppleMotionReport
import me.kavishdevar.librepods.core.data.apple.HeadMediaActions

/** One explicit, foreground media session. A long shake or nod must never
 * repeat a track or volume command, even after the time guard expires. */
class MediaGestureReader(private val actions: HeadMediaActions) {
    private companion object {
        const val COOLDOWN_MS = 1_200L
        const val REST_US = 240_000uL
        const val MAX_GAP_US = 600_000uL
        const val STILL_RATE = .35f
    }

    private val pattern = HeadGesturePattern(actions.directions)
    private var previousTime = -1L
    private var nextAllowed = 0L
    private var needsRest = false
    private var restSince: ULong? = null
    private var previousStamp = 0uL
    private var generation = 0L

    fun accept(report: AppleMotionReport?, nowMs: Long): StemAction? {
        val gap = previousTime >= 0L && nowMs - previousTime !in 0L..600L
        previousTime = nowMs
        if (report == null || !report.hasOrientation) {
            restSince = null
            pattern.accept(null)
            return null
        }
        if (gap) {
            restSince = null
            pattern.accept(null)
        }
        if (needsRest) {
            val time = report.sensorTimestampUs
            if (generation != report.continuity || time < previousStamp || time - previousStamp > MAX_GAP_US) {
                restSince = null
            }
            previousStamp = time
            generation = report.continuity
            if (abs(report.yawRate) < STILL_RATE && abs(report.pitchRate) < STILL_RATE) {
                val start = restSince ?: time
                restSince = start
                if (time - start >= REST_US && nowMs >= nextAllowed) needsRest = false
            } else {
                restSince = null
            }
            return null
        }
        val direction = pattern.accept(report) ?: return null
        val action = actions.action(direction) ?: return null
        nextAllowed = nowMs + COOLDOWN_MS
        needsRest = true
        restSince = null
        pattern.accept(null)
        return action
    }
}
