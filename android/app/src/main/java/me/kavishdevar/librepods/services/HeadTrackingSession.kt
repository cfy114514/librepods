package me.kavishdevar.librepods.services

import java.io.Closeable

/** Desired head-tracking state; a delayed resume cannot borrow a newer user's request. */
internal class HeadTrackingSession : Closeable {
    enum class Consumer { MANUAL, PREVIEW, GESTURE }
    data class Lease(val id: Long, val consumer: Consumer, val peer: String?)
    data class Ticket(val id: Long, val enabled: Boolean, val peer: String?)
    private val leases = mutableMapOf<Consumer, Lease>()
    private var leaseId = 0L
    @Volatile private var ticket = Ticket(0, false, null)
    @Volatile private var closed = false

    @Synchronized fun request(enabled: Boolean, peer: String?): Ticket? {
        if (closed) return null
        if (enabled) acquire(Consumer.MANUAL, peer)
        else leases[Consumer.MANUAL]?.takeIf { it.peer == peer }?.let(::release)
        return ticket
    }

    @Synchronized fun acquire(consumer: Consumer, peer: String?): Lease? {
        if (closed) return null
        val plan = NativeHeadTrackingSession.acquirePlan(ticket.peer != peer, ticket.enabled)
        // A peer switch publishes a disabled ticket before the first lease starts that peer.
        if (plan == NativeHeadTrackingSession.REPLACE) replacePeer(peer)
        val lease = Lease(++leaseId, consumer, peer)
        leases[consumer] = lease
        if (plan != NativeHeadTrackingSession.KEEP) publish(true, peer)
        return lease
    }

    @Synchronized fun release(lease: Lease): Ticket? {
        if (closed || leases[lease.consumer] != lease) return null
        leases.remove(lease.consumer)
        when (NativeHeadTrackingSession.releasePlan(ticket.enabled, leases.isNotEmpty())) {
            NativeHeadTrackingSession.ENABLE -> publish(true, ticket.peer)
            NativeHeadTrackingSession.DISABLE -> publish(false, ticket.peer)
        }
        return ticket
    }

    @Synchronized fun selectPeer(peer: String?) {
        if (!closed && ticket.peer != peer) replacePeer(peer)
    }

    private fun replacePeer(peer: String?) {
        leases.clear()
        publish(false, peer)
    }

    private fun publish(enabled: Boolean, peer: String?) {
        ticket = Ticket(ticket.id + 1, enabled, peer)
    }

    fun capture(): Ticket = ticket
    fun isCurrent(value: Ticket): Boolean = !closed && value == ticket
    fun currentStart(id: Long): Ticket? = ticket.takeIf { !closed && it.id == id && it.enabled }
    @Synchronized override fun close() {
        closed = true
        replacePeer(null)
    }
}

private object NativeHeadTrackingSession {
    init { System.loadLibrary("librepods_core") }

    const val KEEP = 0
    const val ENABLE = 1
    const val DISABLE = 2
    const val REPLACE = 3

    external fun acquirePlan(peerChanged: Boolean, enabled: Boolean): Int
    external fun releasePlan(enabled: Boolean, remainingConsumers: Boolean): Int
}
