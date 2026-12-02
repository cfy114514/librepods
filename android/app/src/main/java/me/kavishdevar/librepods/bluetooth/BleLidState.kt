package me.kavishdevar.librepods.bluetooth

import java.io.Closeable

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

/** Retains the last authenticated lid observation when Android recreates the service. */
internal object ProcessBleLidHistory {
    private class Observation(val peer: String, val irk: String?, var timestampNanos: Long, var lidOpen: Boolean?)

    private var application: Any? = null
    private var owner: Lease? = null
    private var last: Observation? = null

    class Lease internal constructor() : Closeable {
        fun observe(peer: String, irk: String?, timestampNanos: Long, lidOpen: Boolean): Boolean? =
            ProcessBleLidHistory.observe(this, peer, irk, timestampNanos, lidOpen)

        fun reset() = ProcessBleLidHistory.reset(this)

        override fun close() = ProcessBleLidHistory.release(this)
    }

    @Synchronized fun claim(application: Any): Lease {
        if (this.application !== application) {
            this.application = application
            last = null
        }
        return Lease().also { owner = it }
    }

    @Synchronized private fun observe(lease: Lease, peer: String, irk: String?, timestampNanos: Long, lidOpen: Boolean): Boolean? {
        if (owner !== lease) return null
        val previous = last?.takeIf { it.irk == irk && it.peer.equals(peer, ignoreCase = true) }
        if (previous == null) {
            last = Observation(peer, irk, timestampNanos, lidOpen)
            return true
        }
        if (timestampNanos <= previous.timestampNanos) return null
        val changed = previous.lidOpen != lidOpen
        previous.timestampNanos = timestampNanos
        previous.lidOpen = lidOpen
        return changed
    }

    @Synchronized private fun reset(lease: Lease) {
        if (owner === lease) last?.lidOpen = null
    }

    @Synchronized private fun release(lease: Lease) {
        if (owner === lease) owner = null
    }
}
