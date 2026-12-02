package me.kavishdevar.librepods.bluetooth

/** Tracks lid changes and arrival time after scan admission. */
internal class BleLidState {
    private var current: Boolean? = null
    private var lastDeliveryMillis = 0L

    fun observe(lidOpen: Boolean, deliveredAtMillis: Long): Boolean {
        lastDeliveryMillis = deliveredAtMillis
        if (current == lidOpen) return false
        current = lidOpen
        return true
    }

    fun closeIfTimedOut(now: Long, timeoutMillis: Long): Boolean {
        if (current != true || now - lastDeliveryMillis <= timeoutMillis) return false
        current = false
        return true
    }

    fun reset() {
        current = null
        lastDeliveryMillis = 0
    }
}
