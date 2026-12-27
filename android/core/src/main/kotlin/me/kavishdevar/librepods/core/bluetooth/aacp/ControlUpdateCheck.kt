package me.kavishdevar.librepods.core.bluetooth.aacp

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import me.kavishdevar.librepods.core.bluetooth.aacp.packet.ControlCommandPacket
import me.kavishdevar.librepods.core.bluetooth.aacp.types.ControlCommandIdentifier
import me.kavishdevar.librepods.core.devices.PacketDestination

enum class ControlUpdateStatus { WAITING, RECEIVED, NO_REPLY, NOT_SENT }

/** Identity ties an explicit retry to one failed full read on one connection. */
class ControlRecovery internal constructor(val session: Long, internal val start: Long)

sealed interface ControlRequest {
    data object All : ControlRequest
    data object HoldModes : ControlRequest
    data class Microphone(val choice: MicrophoneMode? = null) : ControlRequest
}

data class ControlUpdate(
    val session: Long,
    val status: ControlUpdateStatus,
    val request: ControlRequest = ControlRequest.All,
) {
    /** Reads share one cooldown. A completed read must not block an explicit edit. */
    fun allows(next: ControlRequest): Boolean {
        if (status == ControlUpdateStatus.WAITING) return false
        val previousChoice = (request as? ControlRequest.Microphone)?.choice
        val nextChoice = (next as? ControlRequest.Microphone)?.choice
        return previousChoice != nextChoice
    }
}

/**
 * One explicit read or microphone selection on an existing control socket.
 * A report can arrive during flush. Count it only if the request was sent and
 * a decoded report from this session arrived within the observation window.
 */
internal class ControlUpdateCheck(private val now: () -> Long) {
    private class Attempt(val session: Long, val request: ControlRequest, val start: Long) {
        var heardControls = false
        var sending = false
        var sent = false
        var received = false
    }

    private val state = MutableStateFlow<ControlUpdate?>(null)
    val updates = state.asStateFlow()
    private val offer = MutableStateFlow<ControlRecovery?>(null)
    val recovery = offer.asStateFlow()
    private var current: Attempt? = null

    @Synchronized
    fun request(
        scope: CoroutineScope,
        session: Long,
        target: ControlRequest,
        write: (begin: () -> Boolean) -> Boolean
    ): Boolean {
        if (!scope.isActive || state.value?.allows(target) == false) return false
        val attempt = Attempt(session, target, now())
        offer.value = null
        current = attempt
        state.value = ControlUpdate(session, ControlUpdateStatus.WAITING, target)
        // Run the deadline independently. Neither a blocked writer nor a queue of
        // unrelated slider edits should leave the UI waiting indefinitely.
        scope.launch {
            delay(RESPONSE_MS)
            synchronized(this@ControlUpdateCheck) {
                if (current === attempt && waiting()) {
                    finish(if (attempt.sent) ControlUpdateStatus.NO_REPLY else ControlUpdateStatus.NOT_SENT)
                }
            }
            delay(RESULT_MS)
            val retry = synchronized(this@ControlUpdateCheck) {
                if (current !== attempt) return@launch
                current = null
                state.value = null
                offer.value
            } ?: return@launch
            delay((RETRY_MS - (now() - retry.start)).coerceIn(0, RETRY_MS))
            synchronized(this@ControlUpdateCheck) {
                if (offer.value === retry) offer.value = null
            }
        }
        scope.launch {
            val sent = try {
                write { begin(attempt) }
            } catch (_: java.io.IOException) { false }
            synchronized(this@ControlUpdateCheck) {
                if (current !== attempt || !waiting()) return@synchronized
                attempt.sent = sent && attempt.sending
                if (!attempt.sent) finish(ControlUpdateStatus.NOT_SENT)
                else if (attempt.received) finish(ControlUpdateStatus.RECEIVED)
            }
        }
        return true
    }

    @Synchronized
    private fun begin(attempt: Attempt): Boolean {
        if (current !== attempt || attempt.sending || !waiting() || !inTime(attempt)) return false
        attempt.sending = true
        return true
    }

    @Synchronized
    fun report(session: Long, packet: ControlCommandPacket) {
        if (packet.destination != PacketDestination.HOST) return
        if (offer.value?.session == session) offer.value = null
        val attempt = current ?: return
        if (attempt.session != session) return
        attempt.heardControls = true
        if (!attempt.sending || !waiting() || !inTime(attempt)) return
        val command = packet.controlCommand
        when (val request = attempt.request) {
            ControlRequest.All -> Unit
            ControlRequest.HoldModes -> if (command.identifier != ControlCommandIdentifier.LISTENING_MODE_CONFIGS ||
                command.value.size != 1) return
            is ControlRequest.Microphone -> {
                val reported = MicrophoneMode.from(command) ?: return
                if (request.choice != null && request.choice != reported) return
            }
        }
        attempt.received = true
        if (attempt.sent) finish(ControlUpdateStatus.RECEIVED)
    }

    @Synchronized
    fun canRecover(retry: ControlRecovery): Boolean {
        if (offer.value !== retry) return false
        if (now() - retry.start in 0L until RETRY_MS) return true
        offer.value = null
        return false
    }

    @Synchronized
    fun clear() {
        current = null
        state.value = null
        offer.value = null
    }

    private fun inTime(attempt: Attempt) = now() - attempt.start in 0L until RESPONSE_MS
    private fun waiting() = state.value?.status == ControlUpdateStatus.WAITING
    private fun finish(status: ControlUpdateStatus) {
        val attempt = current ?: return
        if (attempt.request == ControlRequest.All && !attempt.heardControls &&
            (status == ControlUpdateStatus.NO_REPLY || status == ControlUpdateStatus.NOT_SENT)) {
            offer.value = ControlRecovery(attempt.session, attempt.start)
        }
        state.value = state.value?.copy(status = status)
    }

    private companion object {
        const val RESPONSE_MS = 4_000L
        const val RESULT_MS = 4_000L
        const val RETRY_MS = 60_000L
    }
}
