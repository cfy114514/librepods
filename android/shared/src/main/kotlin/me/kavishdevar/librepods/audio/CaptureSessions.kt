package me.kavishdevar.librepods.audio

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

internal enum class CapturePhase { IDLE, STARTING, LISTENING, STOPPING }

/** Keeps a stopped lease current until its worker releases the audio resources. */
internal abstract class CaptureSessions<L : CaptureLease, S>(initial: S) {
    protected var current: L? = null
        private set
    private var nextId = kotlin.random.Random.nextLong(1, Long.MAX_VALUE / 2)
    private val mutableState = MutableStateFlow(initial)
    val state = mutableState.asStateFlow()

    @Synchronized protected fun updateIdle(transform: (S) -> S) {
        if (current == null) mutableState.value = transform(mutableState.value)
    }

    @Synchronized protected fun startSession(create: (Long) -> L, starting: () -> S): L? {
        if (current != null) return null
        val lease = create(++nextId)
        current = lease
        mutableState.value = starting()
        return lease
    }

    @Synchronized fun find(id: Long): L? = current?.takeIf { it.id == id }

    @Synchronized protected fun updateActive(lease: L, transform: (S) -> S) {
        if (current === lease && lease.active) mutableState.value = transform(mutableState.value)
    }

    @Synchronized protected fun stopSession(lease: L?, stopping: (L, S) -> S): L? {
        if (lease == null || current !== lease) return null
        mutableState.value = stopping(lease, mutableState.value)
        return lease
    }

    @Synchronized protected fun finishSession(lease: L, finished: (S) -> S) {
        if (current !== lease) return
        current = null
        mutableState.value = finished(mutableState.value)
    }
}
