package me.kavishdevar.librepods.services

import android.bluetooth.BluetoothDevice
import android.content.Intent
import android.os.ParcelUuid
import android.os.SystemClock
import androidx.annotation.MainThread
import androidx.core.content.IntentCompat
import me.kavishdevar.librepods.core.bluetooth.MacAddress

/** Resolve only bonded accessories. A Bluetooth name or an audio profile alone is insufficient. */
internal class AccessoryServices(private val now: () -> Long = SystemClock::elapsedRealtime) {
    private val pending = mutableMapOf<MacAddress, Long>()
    private val aacp = ParcelUuid.fromString("74ec2172-0bad-4d01-8f77-997b2be0722a")

    // Android may send the result before BluetoothDevice.getUuids() reflects it. A failed
    // ACTION_UUID must end this request, never synchronously start another SDP query.
    @MainThread
    fun supportsAacp(
        address: MacAddress,
        attached: Boolean,
        result: Intent?,
        cached: () -> Array<ParcelUuid>?,
        fetch: () -> Boolean
    ): Boolean {
        if (result != null) {
            forget(address)
            // Android may finish SDP after another host took the pair. Do not
            // resurrect it from the delayed result or from the same stale cache.
            if (!attached) return false
            val reported = IntentCompat.getParcelableArrayExtra(result, BluetoothDevice.EXTRA_UUID, ParcelUuid::class.java)
            if (reported?.any { it == aacp } == true) return true
        }
        val services = cached()
        if (!services.isNullOrEmpty()) {
            forget(address)
            return aacp in services
        }
        if (result == null && attached) {
            // Use the next connection event to recover from lost broadcasts, without a timer.
            val time = now()
            val started = pending[address]
            if (started == null || time - started >= SDP_TIMEOUT_MS) {
                forget(address)
                if (fetch()) pending[address] = time
            }
        }
        return false
    }

    @MainThread fun forget(address: MacAddress) { pending.remove(address) }
    @MainThread fun reset() { pending.clear() }

    private companion object {
        const val SDP_TIMEOUT_MS = 15_000L
    }
}
