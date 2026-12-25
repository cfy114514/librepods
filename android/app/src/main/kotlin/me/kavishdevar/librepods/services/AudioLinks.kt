package me.kavishdevar.librepods.services

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothProfile
import android.bluetooth.BluetoothProfile.A2DP
import android.bluetooth.BluetoothProfile.HEADSET
import android.bluetooth.BluetoothProfile.STATE_CONNECTED
import android.bluetooth.BluetoothProfile.STATE_CONNECTING
import android.bluetooth.BluetoothProfile.STATE_DISCONNECTED
import android.bluetooth.BluetoothProfile.STATE_DISCONNECTING
import android.content.Context
import android.util.Log
import androidx.annotation.MainThread
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import me.kavishdevar.librepods.core.bluetooth.MacAddress

/**
 * A Bluetooth ACL link may exist for SDP, BLE or the control socket alone. Only audio
 * profiles establish that Android wants an automatic attachment to this pair.
 * All mutations and callbacks run on the service's main dispatcher.
 */
internal class AudioLinks(
    private val main: CoroutineScope,
    private val session: (MacAddress) -> Long?,
    private val released: (MacAddress, Long) -> Unit,
) {
    private val states = mapOf(A2DP to mutableMapOf<MacAddress, Int>(), HEADSET to mutableMapOf())
    private val sampled = mutableSetOf<Int>()
    private val parked = mutableMapOf<MacAddress, Long>()
    private val checks = mutableMapOf<MacAddress, Job>()
    private var generation = 0L

    fun attached(address: MacAddress): Boolean = states.values.any { it[address] == STATE_CONNECTED }

    private fun clear(address: MacAddress) {
        checks.remove(address)?.cancel()
    }

    fun park(address: MacAddress, owner: Long) {
        // Ear detection intentionally drops the audio profiles but needs the control
        // socket to observe reinsertion. This exemption ends with that exact session.
        parked[address] = owner
        clear(address)
    }

    fun unpark(address: MacAddress) { parked.remove(address) }

    fun forget(address: MacAddress) {
        clear(address)
        unpark(address)
        // Mark this address absent even if a startup snapshot is still in flight.
        states.forEach { (id, peers) ->
            if (id in sampled) peers.remove(address) else peers[address] = STATE_DISCONNECTED
        }
    }

    fun reset() {
        generation++
        checks.values.forEach { it.cancel() }
        checks.clear()
        parked.clear()
        sampled.clear()
        states.values.forEach { it.clear() }
    }

    fun changed(address: MacAddress, profile: Int, status: Int) {
        val known = states[profile] ?: return
        when (status) {
            STATE_CONNECTED, STATE_CONNECTING, STATE_DISCONNECTING -> known[address] = status
            STATE_DISCONNECTED -> if (profile in sampled) known.remove(address) else known[address] = status
            else -> return
        }
        clear(address)
        if (status != STATE_DISCONNECTED || attached(address)) return
        val owner = session(address) ?: return
        if (parked[address] == owner) return
        checks[address] = main.launch {
            // A2DP and HFP can bounce separately during calls and codec changes.
            delay(3_000)
            checks.remove(address)
            if (session(address) != owner || parked[address] == owner) return@launch
            val gone = states.all { (id, peers) ->
                peers[address]?.let { it == STATE_DISCONNECTED } ?: (id in sampled)
            }
            if (gone) released(address, owner)
        }
    }

    internal fun seed(profile: Int, connected: List<MacAddress>): List<MacAddress> {
        val known = states[profile] ?: return emptyList()
        if (!sampled.add(profile)) return emptyList()
        // Broadcasts received since binding are newer than the initial profile list.
        val fresh = connected.filter { known.putIfAbsent(it, STATE_CONNECTED) == null }
        known.values.removeAll { it == STATE_DISCONNECTED }
        return fresh
    }

    @MainThread
    @SuppressLint("MissingPermission")
    fun start(context: Context, adapter: BluetoothAdapter, discover: (BluetoothDevice) -> Unit) {
        reset()
        val start = generation
        for (id in states.keys) {
            val listener = object : BluetoothProfile.ServiceListener {
                override fun onServiceConnected(profile: Int, proxy: BluetoothProfile) {
                    val connected = try {
                        if (profile != id || generation != start) return
                        proxy.connectedDevices.orEmpty().associateBy { MacAddress(it.address) }
                    } catch (_: RuntimeException) {
                        Log.w("AudioLinks", "Cannot read initial profile connections")
                        return
                    } finally {
                        runCatching { adapter.closeProfileProxy(profile, proxy) }
                    }
                    for (address in seed(profile, connected.keys.toList())) discover(connected.getValue(address))
                }
                override fun onServiceDisconnected(profile: Int) = Unit
            }
            try {
                adapter.getProfileProxy(context, listener, id)
            } catch (_: RuntimeException) {
                Log.w("AudioLinks", "Cannot bind audio profile, waiting for a platform broadcast")
            }
        }
    }
}
