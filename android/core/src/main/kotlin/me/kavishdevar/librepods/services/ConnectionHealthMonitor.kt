package me.kavishdevar.librepods.services

import java.io.Closeable
import me.kavishdevar.librepods.data.ConnectionHealthSnapshot
import me.kavishdevar.librepods.data.HealthAudioProfile
import me.kavishdevar.librepods.data.HealthControlEvidence
import me.kavishdevar.librepods.data.HealthProfileEvidence
import me.kavishdevar.librepods.data.HealthProfileState
import me.kavishdevar.librepods.data.HealthRowKind
import me.kavishdevar.librepods.data.HealthServiceState
import me.kavishdevar.librepods.data.RECONNECT_WINDOW_MS
import me.kavishdevar.librepods.data.connectionHealthIdentity

/** Receives existing service events only. It never binds a profile, connects, or changes policy. */
internal class ConnectionHealthMonitor(private val clock: () -> Long) : Closeable {
    class Selection internal constructor(val peer: String)
    class ControlTicket internal constructor(internal val selection: Selection)
    class ProfileTicket internal constructor(internal val selection: Selection,
        internal val profile: HealthAudioProfile, internal val previous: HealthProfileEvidence?, internal val observedAt: Long)

    private var selected: Selection? = null
    private var generation = 0L
    private var activeControl: ControlTicket? = null
    private var control: HealthControlEvidence? = null
    private val profiles = mutableMapOf<HealthAudioProfile, HealthProfileEvidence>()
    private val reconnects = mutableMapOf<HealthRowKind, ReconnectWindow>()
    private var service = HealthServiceState.STARTING
    private var closed = false
    private var bluetoothInvalidated = false

    @Synchronized fun selectPeer(address: String?): Selection? {
        if (closed) return null
        val peer = connectionHealthIdentity(address)
        if (selected?.peer != peer) resetSelection(peer)
        return selected
    }

    @Synchronized fun selection(): Selection? = selected.takeUnless { closed }

    @Synchronized fun started() {
        if (!closed) service = HealthServiceState.STARTED
    }

    /** Permission loss or adapter shutdown retires same-peer observations and all in-flight work. */
    @Synchronized fun invalidateBluetooth() {
        if (closed || bluetoothInvalidated) return
        resetSelection(selected?.peer)
        bluetoothInvalidated = true
    }

    @Synchronized fun profileChanged(selection: Selection, profile: HealthAudioProfile, state: HealthProfileState,
                                     observedAt: Long = clock()): Boolean {
        if (!current(selection)) return false
        if (observedAt < 0 || observedAt > clock() || observedAt < (profiles[profile]?.observedAt ?: 0L)) return false
        profiles[profile] = HealthProfileEvidence(state, observedAt)
        val kind = when (profile) {
            HealthAudioProfile.MEDIA -> HealthRowKind.MEDIA
            HealthAudioProfile.CALLS -> HealthRowKind.CALLS
        }
        when (state) {
            HealthProfileState.CONNECTED -> record(kind, true, observedAt)
            HealthProfileState.DISCONNECTED -> record(kind, false, observedAt)
            else -> Unit
        }
        bluetoothInvalidated = false
        return true
    }

    /** Optional piggyback on an already-owned profile query; never acquire a proxy for this. */
    @Synchronized fun beginProfileObservation(selection: Selection, profile: HealthAudioProfile): ProfileTicket? =
        if (current(selection)) ProfileTicket(selection, profile, profiles[profile], clock()) else null

    @Synchronized fun profileObserved(ticket: ProfileTicket, state: HealthProfileState): Boolean {
        // A repeated state and timestamp still represents a new event.
        if (!current(ticket.selection) || profiles[ticket.profile] !== ticket.previous) return false
        // The remote read can block after obtaining its result. Completion cannot renew its age.
        return profileChanged(ticket.selection, ticket.profile, state, ticket.observedAt)
    }

    @Synchronized fun controlOpened(selection: Selection): ControlTicket? {
        if (!current(selection)) return null
        val ticket = ControlTicket(selection)
        activeControl = ticket
        val now = clock()
        record(HealthRowKind.CONTROL, true, now)
        control = HealthControlEvidence(connected = true, changedAt = now)
        bluetoothInvalidated = false
        return ticket
    }

    @Synchronized fun controlPacket(ticket: ControlTicket, receivedAt: Long = clock()): Boolean {
        if (!current(ticket.selection) || activeControl !== ticket) return false
        val previous = control ?: return false
        val now = clock()
        if (receivedAt < 0 || receivedAt > now || receivedAt < previous.changedAt ||
            receivedAt < (previous.lastPacketAt ?: 0L)) return false
        // Sensor streams can deliver hundreds of packets per second. One timestamp update per
        // second is enough for the two-minute display window and avoids per-packet UI allocation.
        // Keep the socket reader's receipt time even when publication waits on another lock.
        if (previous.lastPacketAt == null || receivedAt - previous.lastPacketAt >= 1_000L) {
            control = previous.copy(lastPacketAt = receivedAt)
        }
        return true
    }

    @Synchronized fun controlClosed(ticket: ControlTicket): Boolean {
        if (!current(ticket.selection) || activeControl !== ticket) return false
        activeControl = null
        val now = clock()
        record(HealthRowKind.CONTROL, false, now)
        control = HealthControlEvidence(connected = false, changedAt = now)
        return true
    }

    /** Calling this on the bound live service is itself a response, not an OS liveness guarantee. */
    @Synchronized fun snapshot(): ConnectionHealthSnapshot {
        val now = clock()
        return ConnectionHealthSnapshot(
            selected?.peer, generation, service, now, profiles.toMap(), control,
            repeatedSince = buildMap {
                for ((kind, window) in reconnects) window.repeatedSince(now)?.let { put(kind, it) }
            }
        )
    }

    private fun record(kind: HealthRowKind, connected: Boolean, at: Long) {
        reconnects.getOrPut(kind) { ReconnectWindow() }.record(connected, at)
    }

    @Synchronized override fun close() {
        if (closed) return
        closed = true
        service = HealthServiceState.STOPPED
        clearBluetoothEvidence()
    }

    private fun current(selection: Selection): Boolean = !closed && selected === selection

    private fun resetSelection(peer: String?) {
        clearBluetoothEvidence()
        selected = peer?.let(::Selection)
    }

    private fun clearBluetoothEvidence() {
        generation++
        profiles.clear()
        reconnects.clear()
        activeControl = null
        control = null
        bluetoothInvalidated = false
    }
}

/** Three observed losses followed by recovery. Initial connections, partial
 * attempts and repeated broadcasts do not count. No listener or timer needed. */
private class ReconnectWindow {
    private val losses = LongArray(3) { -1L }
    private var oldest = 0
    private var online = false
    private var lostAt = -1L

    fun record(connected: Boolean, at: Long) {
        if (online == connected) return
        online = connected
        if (!connected) {
            lostAt = at
        } else if (lostAt >= 0 && at > lostAt && at - lostAt <= RECONNECT_WINDOW_MS) {
            losses[oldest] = lostAt
            oldest = (oldest + 1) % losses.size
        }
    }

    fun repeatedSince(now: Long): Long? = losses[oldest].takeIf {
        it >= 0 && now >= it && now - it <= RECONNECT_WINDOW_MS
    }
}
