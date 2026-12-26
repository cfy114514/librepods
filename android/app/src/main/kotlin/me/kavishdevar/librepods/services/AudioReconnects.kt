package me.kavishdevar.librepods.services

import android.bluetooth.BluetoothProfile.A2DP
import android.bluetooth.BluetoothProfile.HEADSET
import android.bluetooth.BluetoothProfile.STATE_CONNECTED
import android.bluetooth.BluetoothProfile.STATE_CONNECTING
import android.bluetooth.BluetoothProfile.STATE_DISCONNECTED
import androidx.annotation.MainThread
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import me.kavishdevar.librepods.core.bluetooth.MacAddress

internal enum class Reconnect { Ready, Pending, Failed }

/**
 * Main-thread state for explicit user requests. Android's existing profile observer
 * starts the control connection. Acceptance alone doesn't mean audio is connected.
 */
internal class AudioReconnects(private val main: CoroutineScope, private val links: AudioLinks) {
    private class Attempt {
        val connecting = mutableSetOf<Int>()
        var request: Job? = null
        var deadline: Job? = null

        fun cancel() {
            request?.cancel()
            deadline?.cancel()
        }
    }

    private val attempts = mutableMapOf<MacAddress, Attempt>()
    private val _cards = MutableStateFlow<Map<MacAddress, Reconnect>>(emptyMap())
    val cards = _cards.asStateFlow()
    private var lookup: Job? = null

    @MainThread fun refresh(read: suspend () -> Set<MacAddress>) {
        lookup?.cancel()
        lookup = main.launch {
            val allowed = read()
            ensureActive()
            for (address in attempts.keys - allowed) attempts.remove(address)?.cancel()
            _cards.value = allowed.associateWith { _cards.value[it] ?: Reconnect.Ready }
        }
    }

    @MainThread fun connectFromCard(
        address: MacAddress,
        nearby: Boolean,
        current: () -> Boolean,
        submit: suspend () -> AudioRequest,
        openControl: (fromProfile: Boolean) -> Unit
    ) {
        if (!main.isActive || address in attempts || !current()) return
        when {
            address !in cards.value -> if (nearby) openControl(false)
            !links.needsAudioRequest(address) -> openControl(true)
            // Submit before opening AACP. Opening a new control session changes
            // the generation the binder call must still validate.
            else -> start(address, submit) {
                if (!current()) return@start
                val attached = links.attached(address)
                if (attached || nearby) openControl(attached)
            }
        }
    }

    @MainThread fun start(
        address: MacAddress,
        submit: suspend () -> AudioRequest,
        openControl: () -> Unit
    ) {
        if (!main.isActive || address !in cards.value || address in attempts) return
        val attempt = Attempt()
        attempts[address] = attempt
        _cards.value = cards.value + (address to Reconnect.Pending)
        // An already connected profile need not send another CONNECTED event.
        // Check again after the request, since it may have disconnected meanwhile.
        fun useExistingAudio(): Boolean {
            if (!links.attached(address)) return false
            finish(address, Reconnect.Ready)
            openControl()
            return true
        }
        attempt.deadline = main.launch {
            delay(30_000)
            if (attempts[address] === attempt && !useExistingAudio()) finish(address, Reconnect.Failed)
        }
        attempt.request = main.launch {
            val result = submit()
            if (attempts[address] !== attempt) return@launch
            when (result) {
                AudioRequest.Accepted -> useExistingAudio()
                AudioRequest.Obsolete -> finish(address, Reconnect.Ready)
                AudioRequest.Rejected -> if (!useExistingAudio()) {
                    finish(address, Reconnect.Failed)
                    openControl()
                }
                AudioRequest.Revoked -> {
                    forget(address)
                    openControl()
                }
            }
        }
    }

    @MainThread fun changed(address: MacAddress, profile: Int, status: Int, discover: () -> Unit = {}) {
        if (profile != A2DP && profile != HEADSET) return
        // A duplicate broadcast for the live route must not cancel submission
        // for the missing one or start a new control session ahead of it.
        if (status == STATE_CONNECTED && address in attempts && links.attached(address, profile)) return
        links.changed(address, profile, status)
        if (status == STATE_CONNECTED) {
            connected(address)
            discover()
            return
        }
        val attempt = attempts[address] ?: return
        when (status) {
            STATE_CONNECTING -> attempt.connecting.add(profile)
            STATE_DISCONNECTED -> if (attempt.connecting.remove(profile) && attempt.connecting.isEmpty() &&
                !links.attached(address)) {
                finish(address, Reconnect.Failed)
            }
        }
    }

    @MainThread fun connected(address: MacAddress) = finish(address, Reconnect.Ready)

    @MainThread fun lost(address: MacAddress) {
        if (address in attempts) finish(address, Reconnect.Failed)
    }

    private fun finish(address: MacAddress, status: Reconnect) {
        attempts.remove(address)?.cancel()
        if (address in cards.value && cards.value[address] != status) _cards.value = cards.value + (address to status)
    }

    @MainThread fun forget(address: MacAddress) {
        // A snapshot made before revocation or unpairing must not restore the affordance.
        lookup?.cancel()
        attempts.remove(address)?.cancel()
        _cards.value = cards.value - address
    }

    @MainThread fun reset() {
        lookup?.cancel()
        attempts.values.forEach(Attempt::cancel)
        attempts.clear()
        _cards.value = emptyMap()
    }
}
