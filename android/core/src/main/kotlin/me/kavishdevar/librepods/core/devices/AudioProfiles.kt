package me.kavishdevar.librepods.core.devices

import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothProfile
import android.bluetooth.BluetoothProfile.A2DP
import android.bluetooth.BluetoothProfile.HEADSET
import android.content.pm.PackageManager
import android.os.SystemClock
import android.util.Log
import android.os.Handler
import android.os.Looper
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

    @Synchronized internal fun close() {
        pending.close()
        cancelReconnect()
    }

    private fun cancelReconnect() {
        reconnect?.let(handler::removeCallbacks)
        reconnect = null
    }

    @Synchronized internal fun reconnectA2dp() {
        cancelReconnect()
        val session = device.connectionNumber.value
        submit(A2DP, Purpose.CONNECTION) { proxy ->
            proxy.javaClass.getMethod("disconnect", BluetoothDevice::class.java)
                .invoke(proxy, device.bluetoothDevice)
            synchronized(this) {
                if (pending.isClosed) return@synchronized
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
        val listener = object : BluetoothProfile.ServiceListener {
            override fun onServiceDisconnected(profile: Int) = pending.rejected(ticket)

            override fun onServiceConnected(profile: Int, proxy: BluetoothProfile) {
                val requests = pending.take(ticket)
                try {
                    if (profile != ticket.profile || requests == null) return
                    for (request in requests) {
                        if (pending.isClosed) break
                        try {
                            request.deliver(
                                proxy, device.connectionState.value, device.connectionNumber.value,
                                SystemClock.elapsedRealtime()
                            )
                        } catch (e: Exception) {
                            Log.w("AudioProfiles", "Profile operation failed", e)
                        }
                    }
                } finally {
                    runCatching { adapter.closeProfileProxy(profile, proxy) }
                    if (requests != null) pending.finished(ticket)?.let(::acquire)
                }
            }
        }
        try {
            if (!adapter.getProfileProxy(device.context, listener, ticket.profile)) pending.rejected(ticket)
        } catch (e: Exception) {
            pending.rejected(ticket)
            Log.w("AudioProfiles", "Profile unavailable", e)
        }
    }
}
