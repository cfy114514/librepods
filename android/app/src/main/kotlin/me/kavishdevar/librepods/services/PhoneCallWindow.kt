package me.kavishdevar.librepods.services

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Main-thread telephony callbacks can finish a call while a physical hold waits for dispatch.
 * Use the same elapsed clock as the Bluetooth reader, including time in deep sleep. */
internal class PhoneCallWindow {
    private val active = MutableStateFlow(false)
    val busy = active.asStateFlow()
    private var telephony = false
    private var communication = false
    @Volatile private var endedAt = Long.MIN_VALUE

    fun update(active: Boolean, now: Long): Boolean {
        telephony = active
        return reconcile(now)
    }

    fun audioMode(active: Boolean, now: Long): Boolean {
        communication = active
        return reconcile(now)
    }

    // Telephony and AudioManager can disagree during setup and teardown. VoIP
    // may only change the audio mode. Return true once per new interruption.
    private fun reconcile(now: Long): Boolean {
        val ongoing = telephony || communication
        if (ongoing == active.value) return false
        if (!ongoing) endedAt = now
        active.value = ongoing
        return ongoing
    }

    fun blocks(receivedAt: Long): Boolean = active.value || receivedAt <= endedAt
}
