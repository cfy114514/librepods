package me.kavishdevar.librepods.core.devices

import android.bluetooth.BluetoothProfile.STATE_CONNECTED
import android.bluetooth.BluetoothProfile.STATE_DISCONNECTED
import android.bluetooth.BluetoothProfile.STATE_DISCONNECTING

/** How a profile loss relates to the current ear-removal request. */
enum class WearRelease { NONE, IN_FLIGHT, ACCEPTED }

/**
 * Track one audio profile on one pair. Its proxy queue serializes system
 * calls, but insertion/removal can arrive while a call is still in progress.
 * Only an accepted temporary disconnect grants a matching restore.
 */
internal class WearRoute {
    class Change(val generation: Int, val remove: Boolean)

    private var generation = -1
    private var removed = false
    private var pending: Change? = null
    private var releasing: Change? = null
    private var released = false
    private var observedLoss = false

    @Synchronized fun clear() {
        removed = false
        pending = null
        releasing = null
        released = false
        observedLoss = false
    }

    @Synchronized fun parked(session: Int) = generation == session && removed

    @Synchronized fun releaseState(session: Int) = when {
        generation != session || !removed || !observedLoss -> WearRelease.NONE
        releasing != null -> WearRelease.IN_FLIGHT
        released -> WearRelease.ACCEPTED
        else -> WearRelease.NONE
    }

    @Synchronized fun profileChanged(session: Int, state: Int) {
        if (session != generation) return
        when (state) {
            STATE_DISCONNECTING, STATE_DISCONNECTED -> {
                // An unsent request cannot have caused this loss. Retire even a
                // blocked getConnectionState call that may still return CONNECTED.
                if (pending?.remove == true) pending = null
                if (releasing != null || released) observedLoss = true
            }
            STATE_CONNECTED -> if (observedLoss) {
                // Android restored it independently. A new manual loss no longer
                // belongs to the temporary release, even if the call returns late.
                releasing = null
                released = false
                observedLoss = false
            }
        }
    }

    @Synchronized fun request(session: Int, remove: Boolean): Change? {
        if (session != generation) {
            clear()
            generation = session
        }
        if (remove == removed) return null
        removed = remove
        pending = null
        // If removal is still waiting for a proxy, just invalidate it. Once
        // disconnect starts we need its actual result before deciding to restore.
        if (!remove && releasing == null && !released) return null
        return Change(session, remove).also { pending = it }
    }

    @Synchronized fun current(change: Change) = pending === change

    /** Check once more after the potentially blocking getConnectionState. */
    @Synchronized fun begin(change: Change, state: Int): Boolean {
        if (pending !== change) return false
        pending = null
        if (change.remove) {
            if (state != STATE_CONNECTED) return false
            releasing = change
            released = false
            observedLoss = false
            return true
        }
        val restore = released && (state == STATE_DISCONNECTED || state == STATE_DISCONNECTING)
        released = false
        observedLoss = false
        return restore
    }

    @Synchronized fun finish(change: Change, accepted: Boolean = false) {
        if (pending === change) {
            // Authorization, age or the profile query failed before begin().
            pending = null
            released = false
        }
        if (releasing === change) {
            releasing = null
            released = accepted
        }
    }
}
