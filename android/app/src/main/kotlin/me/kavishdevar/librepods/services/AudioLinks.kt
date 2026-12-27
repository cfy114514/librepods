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
import androidx.annotation.MainThread
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import me.kavishdevar.librepods.core.bluetooth.MacAddress
import me.kavishdevar.librepods.core.devices.AudioProfileListener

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
    // A null timer means grace has elapsed but at least one initial snapshot is outstanding.
    private class Check(val owner: Long) {
        var timer: Job? = null
    }
    private val checks = mutableMapOf<MacAddress, Check>()
    @Volatile private var generation = 0L
    private var onDiscovered: ((BluetoothDevice) -> Unit)? = null

    fun attached(address: MacAddress): Boolean = states.values.any { it[address] == STATE_CONNECTED }

    fun attached(address: MacAddress, profile: Int): Boolean = states[profile]?.get(address) == STATE_CONNECTED

    // AudioManager can still name a disconnected A2DP output. Veto a resume
    // on known profile loss, but a missing startup query is not proof of loss.
    fun mayResumeA2dp(address: MacAddress): Boolean = when (states.getValue(A2DP)[address]) {
        STATE_CONNECTED -> true
        null -> A2DP !in sampled
        else -> false
    }

    // A live call route does not imply that the media route is up, or vice versa.
    // Leave an in-flight second profile alone when the first is already usable.
    fun needsAudioRequest(address: MacAddress): Boolean = !attached(address) ||
        states.values.any { it[address] != STATE_CONNECTED && it[address] != STATE_CONNECTING }

    fun discovery(address: MacAddress, fromProfile: Boolean) = when {
        !attached(address) -> AccessoryDiscovery.BONDED
        fromProfile -> AccessoryDiscovery.PROFILE_CONNECTED
        else -> AccessoryDiscovery.SERVICES_WHILE_ATTACHED
    }

    private fun clear(address: MacAddress) {
        checks.remove(address)?.timer?.cancel()
    }

    fun park(address: MacAddress, owner: Long) {
        // Ear detection intentionally drops the audio profiles but needs the control
        // socket to observe reinsertion. This exemption ends with that exact session.
        if (session(address) != owner) return
        parked[address] = owner
        clear(address)
    }

    fun resumeIfNeeded(
        address: MacAddress,
        owner: Long,
        detecting: Boolean,
        disconnectWhenNotWearing: Boolean,
        wearing: Boolean
    ): Boolean {
        if (detecting && disconnectWhenNotWearing && !wearing) return false
        if (parked[address] != owner || session(address) != owner || !main.isActive) return false
        parked.remove(address)
        // Restoring a profile may fail without a broadcast, e.g. on an unprivileged install.
        checkAfterGrace(address, owner)
        return true
    }

    fun forget(address: MacAddress) {
        clear(address)
        parked.remove(address)
        // Mark this address absent even if a startup snapshot is still in flight.
        states.forEach { (id, peers) ->
            if (id in sampled) peers.remove(address) else peers[address] = STATE_DISCONNECTED
        }
    }

    fun reset() {
        generation++
        onDiscovered = null
        checks.values.forEach { it.timer?.cancel() }
        checks.clear()
        parked.clear()
        sampled.clear()
        states.values.forEach { it.clear() }
    }

    fun changed(address: MacAddress, profile: Int, status: Int) {
        val known = states[profile] ?: return
        val absent = known[address]?.let { it == STATE_DISCONNECTED } ?: (profile in sampled)
        when (status) {
            STATE_CONNECTED, STATE_CONNECTING, STATE_DISCONNECTING -> known[address] = status
            STATE_DISCONNECTED -> if (profile in sampled) known.remove(address) else known[address] = status
            else -> return
        }
        // Only redundant loss broadcasts preserve the deadline. A real transition
        // (including the first answer for an unknown profile) starts a fresh grace period.
        if (!absent || status != STATE_DISCONNECTED) clear(address)
        if (status == STATE_DISCONNECTED) session(address)?.let { checkAfterGrace(address, it) }
    }

    // Only for a connection started by Android's audio profiles. The last profile may have
    // disappeared between the main-thread admission check and the IO connection attempt.
    fun connectedFromProfile(address: MacAddress, owner: Long) = checkAfterGrace(address, owner)

    private fun checkAfterGrace(address: MacAddress, owner: Long) {
        if (!main.isActive || attached(address) || parked[address] == owner || session(address) != owner) return
        if (checks[address]?.owner == owner) return
        clear(address)
        val check = Check(owner)
        checks[address] = check
        check.timer = main.launch {
            // A2DP and HFP can bounce separately during calls and codec changes.
            delay(3_000)
            check.timer = null
            finishCheck(address, check)
        }
    }

    private fun finishCheck(address: MacAddress, check: Check) {
        if (checks[address] !== check || check.timer != null) return
        val owner = check.owner
        if (!main.isActive || session(address) != owner || parked[address] == owner || attached(address)) {
            clear(address)
            return
        }
        // Missing is not disconnected until that profile's startup snapshot arrives.
        if (states.any { (id, peers) -> id !in sampled && address !in peers }) return
        checks.remove(address)
        if (states.values.all { (it[address] ?: STATE_DISCONNECTED) == STATE_DISCONNECTED }) {
            released(address, owner)
        }
    }

    internal fun seed(profile: Int, connected: List<MacAddress>): List<MacAddress> {
        val known = states[profile] ?: return emptyList()
        if (!sampled.add(profile)) return emptyList()
        // Broadcasts received since binding are newer than the initial profile list.
        val fresh = connected.filter { known.putIfAbsent(it, STATE_CONNECTED) == null }
        known.values.removeAll { it == STATE_DISCONNECTED }
        fresh.forEach(::clear)
        checks.toList().forEach { (address, check) -> finishCheck(address, check) }
        return fresh
    }

    @MainThread
    fun start(context: Context, adapter: BluetoothAdapter, discover: (BluetoothDevice) -> Unit) {
        reset()
        onDiscovered = discover
        for (id in states.keys) Snapshot(this, adapter, id, generation).bind(context)
    }

    private class Snapshot(
        links: AudioLinks,
        adapter: BluetoothAdapter,
        profile: Int,
        private val started: Long
    ) : AudioProfileListener<AudioLinks>(links, adapter, profile) {
        override fun current(owner: AudioLinks) = owner.generation == started && owner.main.isActive

        @SuppressLint("MissingPermission")
        override fun use(owner: AudioLinks, proxy: BluetoothProfile) {
            val connected = proxy.connectedDevices.orEmpty().associateBy { MacAddress(it.address) }
            owner.main.launch {
                if (!current(owner)) return@launch
                val discover = owner.onDiscovered ?: return@launch
                for (address in owner.seed(requested, connected.keys.toList())) discover(connected.getValue(address))
            }
        }
    }
}
