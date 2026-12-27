package me.kavishdevar.librepods.core.devices

import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothProfile
import android.bluetooth.BluetoothProfile.A2DP
import android.bluetooth.BluetoothProfile.HEADSET
import android.content.pm.PackageManager
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import me.kavishdevar.librepods.services.PendingProfileRequests

/** Android may accept getProfileProxy and never call either listener method. */
class AudioProfiles internal constructor(private val device: Device<*, *, *>) {
    private enum class Purpose { POLICY, CONNECTION }
    internal class Request<T>(
        private val generation: Int,
        private val created: Long,
        private val action: (T) -> Unit
    ) {
        fun deliver(proxy: T, state: ConnectionState, currentGeneration: Int, now: Long) {
            // The generation advances on the next successful connection, not on disconnect.
            // Ear detection can drop both audio profiles while its control link is still live.
            if (state == ConnectionState.CONNECTED && generation == currentGeneration &&
                now - created in 0L..8_000L) action(proxy)
        }
    }
    private val pending = PendingProfileRequests<Int, Purpose, Request<BluetoothProfile>>(
        setOf(A2DP, HEADSET), Purpose.entries.toSet()
    )
    private val adapter get() = device.bluetoothAdapter

    internal fun policy(profile: Int, enabled: Boolean) {
        val permission = if (profile == HEADSET) "android.permission.MODIFY_PHONE_STATE"
            else "android.permission.BLUETOOTH_PRIVILEGED"
        if (device.context.checkSelfPermission(permission) != PackageManager.PERMISSION_GRANTED) return
        submit(profile, Purpose.POLICY) { proxy ->
            proxy.javaClass.getMethod("setConnectionPolicy", BluetoothDevice::class.java, Int::class.java)
                .invoke(proxy, device.bluetoothDevice, if (enabled) 100 else 0)
        }
    }

    private val handler = Handler(Looper.getMainLooper())
    private var reconnect: Runnable? = null
    private var a2dpChange = 0L

    @Synchronized internal fun close() {
        pending.close()
        cancelReconnect()
    }

    private fun cancelReconnect() {
        a2dpChange++
        reconnect?.let(handler::removeCallbacks)
        reconnect = null
    }

    @Synchronized internal fun reconnectA2dp() {
        cancelReconnect()
        val session = device.connectionNumber.value
        val change = a2dpChange
        submit(A2DP, Purpose.CONNECTION) { proxy ->
            proxy.javaClass.getMethod("disconnect", BluetoothDevice::class.java)
                .invoke(proxy, device.bluetoothDevice)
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
        if (profile == A2DP) cancelReconnect()
        submit(profile, Purpose.CONNECTION) { proxy ->
            proxy.javaClass.getMethod(if (connect) "connect" else "disconnect", BluetoothDevice::class.java)
                .invoke(proxy, device.bluetoothDevice)
        }
    }

    private fun submit(profile: Int, purpose: Purpose, action: (BluetoothProfile) -> Unit) {
        val request = Request(device.connectionNumber.value, SystemClock.elapsedRealtime(), action)
        val offer = pending.offer(profile, purpose, request) ?: return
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
