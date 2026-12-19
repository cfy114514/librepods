package me.kavishdevar.librepods.bluetooth

import java.io.Closeable
import java.security.MessageDigest
import java.util.Locale

/** Keeps authenticated lid transitions separate from the lifetime of their presentation. */
internal class BleLidState {
    private var current: Boolean? = null
    private var lastDeliveryMillis = 0L
    private var awaitingExpiry = false

    fun observe(lidOpen: Boolean, deliveredAtMillis: Long, transition: Boolean = current != lidOpen): Boolean {
        lastDeliveryMillis = deliveredAtMillis
        current = lidOpen
        if (transition) awaitingExpiry = lidOpen
        return transition
    }

    fun expireIfTimedOut(now: Long, timeoutMillis: Long): Boolean {
        if (!awaitingExpiry || now - lastDeliveryMillis <= timeoutMillis) return false
        pause()
        return true
    }

    fun pause() { awaitingExpiry = false }

    fun reset() {
        current = null
        pause()
    }
}

/** Shares authenticated lid observations across service instances. */
internal object ProcessBleLidHistory {
    data class Opening(val identity: String, val timestampNanos: Long, val counter: Int)

    interface Checkpoint {
        fun read(): Opening?
        fun write(opening: Opening?)
    }

    private class Observation(
        val peer: String,
        val irk: String?,
        val identity: String?,
        var timestampNanos: Long,
        var lidOpen: Boolean?,
        var counter: Int
    )

    private var application: Any? = null
    private var owner: Lease? = null
    private var last: Observation? = null
    private var disconnectedPeer: String? = null
    private var checkpoint: Checkpoint? = null
    private var restored: Opening? = null
    private var loadedCheckpoint = false
    private var resetBeforeLoad = false

    class Lease internal constructor() : Closeable {
        fun prepare(openCheckpoint: () -> Checkpoint?) = ProcessBleLidHistory.prepare(this, openCheckpoint)

        fun observe(peer: String, irk: String?, timestampNanos: Long, lidOpen: Boolean, counter: Int): Boolean? =
            ProcessBleLidHistory.observe(this, peer, irk, timestampNanos, lidOpen, counter)

        fun reset(disconnectedPeer: String? = null) = ProcessBleLidHistory.reset(this, disconnectedPeer)

        fun classicConnected(peer: String) = ProcessBleLidHistory.classicConnected(this, peer)

        override fun close() = ProcessBleLidHistory.release(this)
    }

    @Synchronized fun claim(application: Any): Lease {
        if (this.application !== application) {
            this.application = application
            last = null
            disconnectedPeer = null
            checkpoint = null
            restored = null
            loadedCheckpoint = false
            resetBeforeLoad = false
        }
        return Lease().also { owner = it }
    }

    private fun prepare(lease: Lease, openCheckpoint: () -> Checkpoint?) {
        synchronized(this) { if (owner !== lease || loadedCheckpoint) return }
        val storage = openCheckpoint()
        val saved = storage?.read()
        synchronized(this) {
            if (owner !== lease || loadedCheckpoint) return
            checkpoint = storage
            loadedCheckpoint = true
            if (resetBeforeLoad) storage?.write(null) else restored = saved
        }
    }

    @Synchronized private fun observe(
        lease: Lease, peer: String, irk: String?, timestampNanos: Long, lidOpen: Boolean, counter: Int
    ): Boolean? {
        if (owner !== lease) return null
        val previous = last?.takeIf { it.irk == irk && it.peer.equals(peer, ignoreCase = true) }
        if (previous == null) {
            val identity = if (checkpoint != null && peer.isNotEmpty() && irk != null) {
                val input = "${peer.uppercase(Locale.ROOT)}\u0000$irk".encodeToByteArray()
                MessageDigest.getInstance("SHA-256").digest(input).toHexString()
            } else null
            val opening = restored?.takeIf { it.identity == identity }
            if (opening != null && timestampNanos <= opening.timestampNanos) return null
            restored = null
            last = Observation(peer, irk, identity, timestampNanos, lidOpen, counter)
            val sameOpening = lidOpen && opening?.counter == counter
            if (!sameOpening) saveOpening(identity, timestampNanos, lidOpen, counter)
            return !sameOpening
        }
        if (timestampNanos <= previous.timestampNanos) return null
        val changed = previous.lidOpen != lidOpen
        val counterChanged = previous.counter != counter
        previous.timestampNanos = timestampNanos
        previous.lidOpen = lidOpen
        previous.counter = counter
        // Keep the in-process transition rule. Only a cold restore compares its first open counter.
        if (changed || (lidOpen && counterChanged)) saveOpening(previous.identity, timestampNanos, lidOpen, counter)
        return changed
    }

    private fun saveOpening(identity: String?, timestampNanos: Long, lidOpen: Boolean, counter: Int) {
        checkpoint?.write(identity?.takeIf { lidOpen }?.let { Opening(it, timestampNanos, counter) })
    }

    @Synchronized private fun reset(lease: Lease, disconnectedPeer: String?): Boolean {
        if (owner !== lease || (disconnectedPeer != null && this.disconnectedPeer == disconnectedPeer)) return false
        this.disconnectedPeer = disconnectedPeer
        if (!loadedCheckpoint) resetBeforeLoad = true
        if (restored != null || last?.lidOpen == true) checkpoint?.write(null)
        restored = null
        last?.lidOpen = null
        return true
    }

    @Synchronized private fun classicConnected(lease: Lease, peer: String) {
        if (owner === lease && disconnectedPeer == peer) disconnectedPeer = null
    }

    @Synchronized private fun release(lease: Lease) {
        if (owner === lease) owner = null
    }
}
