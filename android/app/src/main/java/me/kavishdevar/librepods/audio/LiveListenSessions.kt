package me.kavishdevar.librepods.audio

import java.util.concurrent.atomic.AtomicBoolean

internal typealias LiveListenPhase = CapturePhase
internal data class LiveListenState(
    val phase: LiveListenPhase = LiveListenPhase.IDLE,
    val error: LiveListenError? = null
)

internal class LiveListenSessions : CaptureSessions<LiveListenSessions.Lease, LiveListenState>(LiveListenState()) {
    internal class Lease(override val id: Long) : CaptureLease {
        private val running = AtomicBoolean(true)
        override val active: Boolean get() = running.get()
        @Volatile var error: LiveListenError? = null
            private set

        @Synchronized fun stop(reason: LiveListenError? = null) {
            if (running.getAndSet(false)) error = reason
        }
    }

    fun begin(): Lease? = startSession(::Lease) { LiveListenState(CapturePhase.STARTING) }

    fun listening(lease: Lease) = updateActive(lease) { LiveListenState(CapturePhase.LISTENING) }

    @Synchronized fun stop(lease: Lease? = null, reason: LiveListenError? = null): Lease? =
        stopSession(lease ?: current) { session, _ ->
            session.stop(reason)
            LiveListenState(CapturePhase.STOPPING)
        }?.let { current }

    fun finish(lease: Lease) = finishSession(lease) { LiveListenState(error = lease.error) }
}

internal object LiveListenController {
    val sessions = LiveListenSessions()
    val state = sessions.state
    @Volatile var gain = 1f
}
