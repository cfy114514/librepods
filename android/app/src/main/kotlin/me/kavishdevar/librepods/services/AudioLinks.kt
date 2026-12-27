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
import me.kavishdevar.librepods.core.devices.WearRelease
import me.kavishdevar.librepods.data.HealthAudioProfile
import me.kavishdevar.librepods.data.HealthProfileEvidence
import me.kavishdevar.librepods.data.HealthProfileState.CONNECTED
import me.kavishdevar.librepods.data.HealthProfileState.CONNECTING
import me.kavishdevar.librepods.data.HealthProfileState.DISCONNECTED
import me.kavishdevar.librepods.data.HealthProfileState.DISCONNECTING

/**
 * A Bluetooth ACL link may exist for SDP, BLE or the control socket alone. Only audio
 * profiles establish that Android wants an automatic attachment to this pair.
 * All mutations and callbacks run on the service's main dispatcher.
 */
internal class AudioLinks(
    private val main: CoroutineScope,
    private val session: (MacAddress) -> Long?,
    private val clock: () -> Long,
    private val observed: (MacAddress, HealthAudioProfile, HealthProfileEvidence) -> Unit = { _, _, _ -> },
    private val wearRelease: (MacAddress, Int) -> WearRelease = { _, _ -> WearRelease.NONE },
    private val released: (MacAddress, Long) -> Unit,
) {
    private val states = listOf(A2DP, HEADSET).associateWith { mutableMapOf<MacAddress, HealthProfileEvidence>() }
    private val sampled = mutableSetOf<Int>()
    private class Removal(val owner: Long, var lastProfile: Int? = null)
    private val parked = mutableMapOf<MacAddress, Removal>()
    // A null timer means grace has elapsed but at least one initial snapshot is outstanding.
    private class Check(val owner: Long) {
        var timer: Job? = null
    }
    private val checks = mutableMapOf<MacAddress, Check>()
    @Volatile private var generation = 0L
    private var onDiscovered: ((BluetoothDevice) -> Unit)? = null
    val deviceCheck = ConnectedAudioCheck(main, clock) { address, profile, at ->
        // A manual positive result can repair a missed connection broadcast.
        // A missing device must never release an existing link.
        val evidence = HealthProfileEvidence(CONNECTED, at)
        val peers = states.getValue(profile)
        if ((peers[address]?.observedAt ?: -1L) <= at) {
            peers[address] = evidence
            clear(address)
            report(address, profile, evidence)
        }
    }

    private fun report(address: MacAddress, profile: Int, evidence: HealthProfileEvidence) {
        observed(address, if (profile == A2DP) HealthAudioProfile.MEDIA else HealthAudioProfile.CALLS, evidence)
    }

    /** The profile snapshot or a broadcast may precede device discovery. Replay only actual
     * connections, never the absence of a peer from the snapshot or a forget() marker. */
    fun reportConnections(address: MacAddress) {
        for ((id, peers) in states) {
            val evidence = peers[address] ?: continue
            if (evidence.state == CONNECTED) report(address, id, evidence)
        }
    }

    fun attached(address: MacAddress): Boolean = states.values.any { it[address]?.state == CONNECTED }

    fun attached(address: MacAddress, profile: Int): Boolean = states[profile]?.get(address)?.state == CONNECTED

    // AudioManager can still name a disconnected A2DP output. Veto a resume
    // on known profile loss, but a missing startup query is not proof of loss.
    fun mayResumeA2dp(address: MacAddress): Boolean = when (states.getValue(A2DP)[address]?.state) {
        CONNECTED -> true
        null -> A2DP !in sampled
        else -> false
    }

    // A live call route does not imply that the media route is up, or vice versa.
    // Leave an in-flight second profile alone when the first is already usable.
    fun needsAudioRequest(address: MacAddress): Boolean = !attached(address) ||
        states.values.any { peers ->
            val state = peers[address]?.state
            state != CONNECTED && state != CONNECTING
        }

    fun discovery(address: MacAddress, fromProfile: Boolean) = when {
        !attached(address) -> AccessoryDiscovery.BONDED
        fromProfile -> AccessoryDiscovery.PROFILE_CONNECTED
        else -> AccessoryDiscovery.SERVICES_WHILE_ATTACHED
    }

    private fun clear(address: MacAddress) {
        checks.remove(address)?.timer?.cancel()
    }

    fun park(address: MacAddress, owner: Long): Boolean {
        // If Android dropped the last profile first, the user may have disconnected
        // from settings. A later ear event must not claim that loss or its deadline.
        if (session(address) != owner || checks[address]?.owner == owner) return false
        parked[address] = Removal(owner)
        return true
    }

    enum class AfterRemoval { NO_CHANGE, RESTORE, CANCEL }

    fun afterRemoval(
        address: MacAddress,
        owner: Long,
        detecting: Boolean,
        disconnectWhenNotWearing: Boolean,
        wearing: Boolean
    ): AfterRemoval {
        if (detecting && disconnectWhenNotWearing && !wearing) return AfterRemoval.NO_CHANGE
        val removal = parked[address]
        if (removal?.owner != owner || session(address) != owner || !main.isActive) return AfterRemoval.NO_CHANGE
        parked.remove(address)
        val last = removal.lastProfile
        if (last != null && !attached(address) && wearRelease(address, last) == WearRelease.NONE) {
            // A manual final loss overrides an earlier automatic loss of the other
            // profile. Keep Android's original release deadline even on rapid insertion.
            return AfterRemoval.CANCEL
        }
        clear(address)
        // Restoring a profile may fail without a broadcast, e.g. on an unprivileged install.
        checkAfterGrace(address, owner)
        return AfterRemoval.RESTORE
    }

    fun forget(address: MacAddress) {
        deviceCheck.changed(address)
        clear(address)
        parked.remove(address)
        // Mark this address absent even if a startup snapshot is still in flight.
        states.forEach { (id, peers) ->
            if (id in sampled) peers.remove(address) else peers[address] = HealthProfileEvidence(DISCONNECTED, clock())
        }
    }

    fun reset() {
        deviceCheck.reset()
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
        val absent = known[address]?.let { it.state == DISCONNECTED } ?: (profile in sampled)
        val state = when (status) {
            STATE_CONNECTED -> CONNECTED
            STATE_CONNECTING -> CONNECTING
            STATE_DISCONNECTED -> DISCONNECTED
            STATE_DISCONNECTING -> DISCONNECTING
            else -> return
        }
        deviceCheck.changed(address)
        val evidence = HealthProfileEvidence(state, clock())
        if (state == DISCONNECTED && profile in sampled) known.remove(address) else known[address] = evidence
        report(address, profile, evidence)
        // Only redundant loss broadcasts preserve the deadline. A real transition
        // (including the first answer for an unknown profile) starts a fresh grace period.
        if (!absent || status != STATE_DISCONNECTED) clear(address)
        parked[address]?.let { removal ->
            if (state == DISCONNECTING || state == DISCONNECTED && !absent) removal.lastProfile = profile
            if (state == CONNECTED && removal.lastProfile == profile) removal.lastProfile = null
        }
        if (state == DISCONNECTED) session(address)?.let { checkAfterGrace(address, it) }
    }

    // Only for a connection started by Android's audio profiles. The last profile may have
    // disappeared between the main-thread admission check and the IO connection attempt.
    fun connectedFromProfile(address: MacAddress, owner: Long) = checkAfterGrace(address, owner)

    private fun checkAfterGrace(address: MacAddress, owner: Long) {
        if (!main.isActive || attached(address) || session(address) != owner) return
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
        if (!main.isActive || session(address) != owner || attached(address)) {
            clear(address)
            return
        }
        // Missing is not disconnected until that profile's startup snapshot arrives.
        if (states.any { (id, peers) -> id !in sampled && address !in peers }) return
        checks.remove(address)
        if (states.values.all { (it[address]?.state ?: DISCONNECTED) == DISCONNECTED }) {
            // Android may broadcast the loss before returning from disconnect(). Wait
            // until grace expires and require acceptance for this exact final profile.
            val removal = parked[address]?.takeIf { it.owner == owner }
            if (removal?.lastProfile?.let { wearRelease(address, it) } == WearRelease.ACCEPTED) return
            if (removal != null) parked.remove(address)
            released(address, owner)
        }
    }

    internal fun seed(
        profile: Int,
        connected: List<MacAddress>,
        observedAt: Long = clock()
    ): List<MacAddress> {
        val known = states[profile] ?: return emptyList()
        if (!sampled.add(profile)) return emptyList()
        // Broadcasts received since binding are newer than the initial profile list.
        val evidence = HealthProfileEvidence(CONNECTED, observedAt)
        val fresh = connected.filter { known.putIfAbsent(it, evidence) == null }
        known.values.removeAll { it.state == DISCONNECTED }
        for (address in fresh) {
            clear(address)
            report(address, profile, evidence)
        }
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
            // A slow Binder call or a busy main thread must not renew the observation.
            val observedAt = owner.clock()
            val connected = proxy.connectedDevices.orEmpty().associateBy { MacAddress(it.address) }
            owner.main.launch {
                if (!current(owner)) return@launch
                val discover = owner.onDiscovered ?: return@launch
                for (address in owner.seed(requested, connected.keys.toList(), observedAt)) {
                    discover(connected.getValue(address))
                }
            }
        }
    }
}
