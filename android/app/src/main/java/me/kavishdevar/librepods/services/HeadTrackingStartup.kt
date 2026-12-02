package me.kavishdevar.librepods.services

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class HeadTrackingStatus { INACTIVE, STARTING, RECEIVING, UNAVAILABLE }

/** A successful socket write is not evidence that the sensor stream started. */
internal class HeadTrackingStartup<T : Any> {
    private enum class Phase { IDLE, WAITING, WATCHING }
    private val mutableStatus = MutableStateFlow(HeadTrackingStatus.INACTIVE)
    val status = mutableStatus.asStateFlow()
    @Volatile var applied: T? = null
        private set
    private var phase = Phase.IDLE

    @Synchronized fun begin(value: T, enabled: Boolean = true) {
        applied = value
        phase = if (enabled) Phase.WAITING else Phase.IDLE
        mutableStatus.value = if (enabled) HeadTrackingStatus.STARTING else HeadTrackingStatus.INACTIVE
    }

    @Synchronized fun received(value: T) {
        if (applied !== value || phase == Phase.IDLE) return
        phase = Phase.WATCHING
        mutableStatus.value = HeadTrackingStatus.RECEIVING
    }

    @Synchronized fun failed() {
        // Keep the previous binding: late samples from it can still confirm recovery.
        if (phase == Phase.WAITING) phase = Phase.WATCHING
        mutableStatus.value = HeadTrackingStatus.UNAVAILABLE
    }

    /** Claim at most one timeout per attempt; old timers cannot retry a new session. */
    @Synchronized fun timedOut(value: T, canRetry: Boolean): Boolean {
        if (applied !== value || phase != Phase.WAITING) return false
        phase = Phase.WATCHING
        if (!canRetry) mutableStatus.value = HeadTrackingStatus.UNAVAILABLE
        return canRetry
    }

    @Synchronized fun clear(status: HeadTrackingStatus = HeadTrackingStatus.INACTIVE, forgetApplied: Boolean = false) {
        // STOP still needs the last successful packet variant after the sample gate closes.
        if (forgetApplied) applied = null
        phase = Phase.IDLE
        mutableStatus.value = status
    }
}
