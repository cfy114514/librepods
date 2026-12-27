package me.kavishdevar.librepods.core.devices

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothProfile
import android.bluetooth.BluetoothProfile.A2DP
import android.bluetooth.BluetoothProfile.HEADSET
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import me.kavishdevar.librepods.services.PendingProfileRequests

/** Android may accept getProfileProxy and never call either listener method. */
class AudioProfiles internal constructor(private val device: Device<*, *, *>) {
    internal class Request<T>(
        private val generation: Int,
        private val created: Long,
        val discard: () -> Unit = {},
        private val action: (T) -> Unit
    ) {
        fun deliver(proxy: T, state: ConnectionState, currentGeneration: Int, now: Long) {
            // The generation advances on the next successful connection, not on disconnect.
            // Ear detection can drop both audio profiles while its control link is still live.
            if (state == ConnectionState.CONNECTED && generation == currentGeneration &&
                now - created in 0L..8_000L) action(proxy) else discard()
        }
    }
    private val wear = mapOf(A2DP to WearRoute(), HEADSET to WearRoute())
    private val pending = PendingProfileRequests<Int, Unit, Request<BluetoothProfile>>(wear.keys, setOf(Unit)) {
        it.discard()
    }
    private val adapter get() = device.bluetoothAdapter

    /** Temporary profile operations must never edit Android's saved audio preferences. */
    fun parkForRemoval(permitted: () -> Boolean) = wearChange(true, permitted)
    fun restoreAfterRemoval(permitted: () -> Boolean) = wearChange(false, permitted)

    fun profileChanged(profile: Int, state: Int) {
        wear[profile]?.profileChanged(device.connectionNumber.value, state)
    }

    fun releaseState(profile: Int): WearRelease =
        wear[profile]?.releaseState(device.connectionNumber.value) ?: WearRelease.NONE

    @Synchronized fun cancelRemoval() {
        wear.values.forEach { it.clear() }
    }

    @SuppressLint("MissingPermission")
    @Synchronized private fun wearChange(removed: Boolean, permitted: () -> Boolean) {
        if (pending.isClosed || device.connectionState.value != ConnectionState.CONNECTED) return
        val generation = device.connectionNumber.value
        for ((profile, route) in wear) {
            val change = route.request(generation, removed) ?: continue
            if (profile == A2DP) cancelReconnect()
            submit(profile, generation, discard = { route.finish(change) }) { proxy ->
                fun current() = !pending.isClosed && device.connectionNumber.value == generation &&
                    device.connectionState.value == ConnectionState.CONNECTED && route.current(change) && permitted()
                var accepted = false
                try {
                    if (!current()) return@submit
                    val state = proxy.getConnectionState(device.bluetoothDevice)
                    if (!current() || !route.begin(change, state)) return@submit
                    accepted = proxy.setConnected(!change.remove)
                } finally {
                    route.finish(change, accepted)
                }
            }
        }
    }

    private fun BluetoothProfile.setConnected(connect: Boolean) =
        javaClass.getMethod(if (connect) "connect" else "disconnect", BluetoothDevice::class.java)
            .invoke(this, device.bluetoothDevice) == true

    private val handler = Handler(Looper.getMainLooper())
    private var reconnect: Runnable? = null
    private var a2dpChange = 0L

    @Synchronized internal fun close() {
        pending.close()
        cancelRemoval()
        cancelReconnect()
    }

    private fun cancelReconnect() {
        a2dpChange++
        reconnect?.let(handler::removeCallbacks)
        reconnect = null
    }

    @Synchronized internal fun reconnectA2dp() {
        val session = device.connectionNumber.value
        val route = wear.getValue(A2DP)
        if (route.parked(session)) return
        route.clear()
        cancelReconnect()
        val change = a2dpChange
        submit(A2DP, session) { proxy ->
            proxy.setConnected(false)
            synchronized(this) {
                // A later explicit route change can arrive while the system
                // disconnect call is blocked. It supersedes this delayed reconnect.
                if (pending.isClosed || change != a2dpChange) return@synchronized
                val task = object : Runnable {
                    override fun run() {
                        synchronized(this@AudioProfiles) {
                            if (reconnect === this && session == device.connectionNumber.value &&
                                device.connectionState.value == ConnectionState.CONNECTED) connection(A2DP, true)
                        }
                    }
                }
                reconnect = task
                handler.postDelayed(task, 500)
            }
        }
    }

    @Synchronized internal fun connection(profile: Int, connect: Boolean) {
        wear.getValue(profile).clear()
        if (profile == A2DP) cancelReconnect()
        submit(profile, device.connectionNumber.value) { it.setConnected(connect) }
    }

    private fun submit(
        profile: Int, generation: Int, discard: () -> Unit = {}, action: (BluetoothProfile) -> Unit
    ) {
        val request = Request(generation, SystemClock.elapsedRealtime(), discard, action)
        val offer = pending.offer(profile, Unit, request) ?: return
        if (offer.acquire) acquire(offer.ticket)
    }

    private fun acquire(ticket: PendingProfileRequests.Ticket<Int>) {
        Listener(this, adapter, ticket).bind(device.context)
    }

    private class Listener(
        owner: AudioProfiles,
        adapter: BluetoothAdapter,
        private val ticket: PendingProfileRequests.Ticket<Int>
    ) : AudioProfileListener<AudioProfiles>(owner, adapter, ticket.profile) {
        override fun current(owner: AudioProfiles) = owner.pending.contains(ticket)
        override fun rejected(owner: AudioProfiles) = owner.pending.rejected(ticket)

        override fun use(owner: AudioProfiles, proxy: BluetoothProfile) {
            val requests = owner.pending.take(ticket) ?: return
            owner.applyRequests(proxy, requests)
        }

        override fun released(owner: AudioProfiles) {
            owner.pending.finished(ticket)?.let(owner::acquire)
        }
    }

    private fun applyRequests(proxy: BluetoothProfile, requests: List<Request<BluetoothProfile>>) {
        for (request in requests) {
            if (pending.isClosed) return
            try {
                request.deliver(
                    proxy, device.connectionState.value, device.connectionNumber.value,
                    SystemClock.elapsedRealtime()
                )
            } catch (e: Exception) {
                Log.w("AudioProfiles", "Profile operation failed: ${e.javaClass.simpleName}")
            }
        }
    }
}
