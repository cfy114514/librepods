package me.kavishdevar.librepods.services

/** Main-thread telephony callbacks can finish a call while a physical hold waits for dispatch.
 * Use the same elapsed clock as the Bluetooth reader, including time in deep sleep. */
internal class PhoneCallWindow {
    private var busy = false
    private var endedAt = Long.MIN_VALUE

    fun update(active: Boolean, now: Long) {
        if (busy && !active) endedAt = now
        busy = active
    }

    fun blocks(receivedAt: Long): Boolean = busy || receivedAt <= endedAt
}
