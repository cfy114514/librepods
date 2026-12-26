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
internal class AudioReconnects(private val main: CoroutineScope) {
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

    @MainThread fun start(
        address: MacAddress,
        submit: suspend () -> AudioRequest,
        fallback: () -> Unit
    ) {
        if (!main.isActive || address !in cards.value || address in attempts) return
        val attempt = Attempt()
        attempts[address] = attempt
        _cards.value = cards.value + (address to Reconnect.Pending)
        attempt.deadline = main.launch {
            delay(30_000)
            if (attempts[address] === attempt) finish(address, Reconnect.Failed)
        }
        attempt.request = main.launch {
            val result = submit()
            if (attempts[address] !== attempt) return@launch
            when (result) {
                AudioRequest.Accepted -> Unit
                AudioRequest.Obsolete -> finish(address, Reconnect.Ready)
                AudioRequest.Rejected -> {
                    finish(address, Reconnect.Failed)
                    fallback()
                }
                AudioRequest.Revoked -> {
                    forget(address)
                    fallback()
                }
            }
        }
    }

    @MainThread fun changed(address: MacAddress, profile: Int, status: Int) {
        if (profile != A2DP && profile != HEADSET) return
        if (status == STATE_CONNECTED) {
            connected(address)
            return
        }
        val attempt = attempts[address] ?: return
        when (status) {
            STATE_CONNECTING -> attempt.connecting.add(profile)
            STATE_DISCONNECTED -> if (attempt.connecting.remove(profile) && attempt.connecting.isEmpty()) {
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
