package me.kavishdevar.librepods.services

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class HeadTrackingStatus { INACTIVE, STARTING, RECEIVING, UNAVAILABLE }

/** A successful socket write is not evidence that the sensor stream started. */
internal class HeadTrackingStartup<T : Any> {
    private val mutableStatus = MutableStateFlow(HeadTrackingStatus.INACTIVE)
    val status = mutableStatus.asStateFlow()
    @Volatile var applied: T? = null
        private set
    private var state = 0

    @Synchronized fun begin(value: T, enabled: Boolean = true) {
        applied = value
        advance(NativeHeadTrackingStartup.BEGIN, if (enabled) 1 else 0)
    }

    @Synchronized fun received(value: T) {
        // Steady motion and closed sample gates leave the native state unchanged.
        if (applied !== value || state == NativeHeadTrackingStartup.STREAM_RECEIVING ||
            state and NativeHeadTrackingStartup.PHASE_MASK == 0) return
        advance(NativeHeadTrackingStartup.RECEIVED)
    }

    @Synchronized fun failed() {
        // Keep the previous binding: late samples from it can still confirm recovery.
        advance(NativeHeadTrackingStartup.FAILED)
    }

    /** Claim at most one timeout per attempt; old timers cannot retry a new session. */
    @Synchronized fun timedOut(value: T, canRetry: Boolean): Boolean {
        if (applied !== value) return false
        return advance(NativeHeadTrackingStartup.TIMEOUT, if (canRetry) 1 else 0)
    }

    @Synchronized fun clear(status: HeadTrackingStatus = HeadTrackingStatus.INACTIVE, forgetApplied: Boolean = false) {
        // STOP still needs the last successful packet variant after the sample gate closes.
        if (forgetApplied) applied = null
        advance(NativeHeadTrackingStartup.CLEAR, status.ordinal)
    }

    private fun advance(event: Int, argument: Int = 0): Boolean {
        val result = NativeHeadTrackingStartup.transition(state, event, argument)
        state = result and NativeHeadTrackingStartup.STATE_MASK
        mutableStatus.value = HeadTrackingStatus.entries[state and NativeHeadTrackingStartup.STATUS_MASK]
        return result and NativeHeadTrackingStartup.RETRY != 0
    }
}

private object NativeHeadTrackingStartup {
    init { System.loadLibrary("librepods_core") }

    const val BEGIN = 0
    const val RECEIVED = 1
    const val FAILED = 2
    const val TIMEOUT = 3
    const val CLEAR = 4

    const val STATUS_MASK = 0b0011
    const val PHASE_MASK = 0b1100
    const val STATE_MASK = STATUS_MASK or PHASE_MASK
    const val STREAM_RECEIVING = 0b1010
    const val RETRY = 0b10000

    /** Status in the low two bits, phase in the next two, followed by a one-shot retry flag. */
    external fun transition(state: Int, event: Int, argument: Int): Int
}
