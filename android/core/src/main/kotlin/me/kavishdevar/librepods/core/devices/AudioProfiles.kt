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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.asExecutor
import me.kavishdevar.librepods.services.PendingProfileRequests
import java.lang.ref.WeakReference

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
        io.execute {
            if (!pending.contains(ticket)) return@execute
            try {
                val listener = Listener(this, adapter, ticket)
                if (!adapter.getProfileProxy(device.context.applicationContext, listener, ticket.profile)) {
                    pending.rejected(ticket)
                }
            } catch (e: Exception) {
                pending.rejected(ticket)
                Log.w("AudioProfiles", "Profile unavailable", e)
            }
        }
    }

    // The framework can outlive this device. Keep the actions only in its
    // queue, and still close an orphan proxy if the owning device goes away.
    private class Listener(
        owner: AudioProfiles,
        private val adapter: BluetoothAdapter,
        private val ticket: PendingProfileRequests.Ticket<Int>
    ) : BluetoothProfile.ServiceListener {
        private val recipient = WeakReference(owner)
        private val delivered = mutableListOf<WeakReference<BluetoothProfile>>()

        override fun onServiceDisconnected(profile: Int) {
            recipient.get()?.pending?.rejected(ticket)
        }

        override fun onServiceConnected(profile: Int, proxy: BluetoothProfile) {
            val first = synchronized(this) {
                if (delivered.any { it.get() === proxy }) return
                delivered.add(WeakReference(proxy))
                delivered.size == 1
            }
            val owner = if (first) recipient.get() else null
            val requests = owner?.pending?.take(ticket)
            // A cancelled device must not cancel the framework's proxy release.
            io.execute {
                try {
                    if (profile == ticket.profile && owner != null && requests != null) {
                        owner.applyRequests(proxy, requests)
                    }
                } finally {
                    runCatching { adapter.closeProfileProxy(profile, proxy) }
                    if (owner != null && requests != null) owner.pending.finished(ticket)?.let(owner::acquire)
                }
            }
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
                Log.w("AudioProfiles", "Profile operation failed", e)
            }
        }
    }

    private companion object {
        val io = Dispatchers.IO.asExecutor()
    }
}
