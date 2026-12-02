package me.kavishdevar.librepods.bluetooth

/** Keeps authenticated lid transitions separate from the lifetime of their presentation. */
internal class BleLidState {
    private var current: Boolean? = null
    private var lastDeliveryMillis = 0L
    private var awaitingExpiry = false

    fun observe(lidOpen: Boolean, deliveredAtMillis: Long): Boolean {
        lastDeliveryMillis = deliveredAtMillis
        if (current == lidOpen) return false
        current = lidOpen
        awaitingExpiry = lidOpen
        return true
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
