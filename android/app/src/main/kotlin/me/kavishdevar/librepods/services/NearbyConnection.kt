package me.kavishdevar.librepods.services

import android.media.AudioDeviceInfo
import androidx.annotation.MainThread
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import me.kavishdevar.librepods.core.bluetooth.MacAddress
import me.kavishdevar.librepods.core.data.apple.AccessoryState
import me.kavishdevar.librepods.core.devices.ConnectionState

internal data class NearbyReport(
    val session: Long,
    val connection: ConnectionState,
    val enabled: Boolean,
    val activity: AccessoryState,
    val lidOpen: Boolean?,
    val lastDisconnected: Long
) {
    fun canStart(now: Long) = enabled && connection == ConnectionState.AVAILABLE &&
        activity == AccessoryState.Disconnected && outsideCooldown(now)

    fun outsideCooldown(now: Long) = lastDisconnected < 0 || now - lastDisconnected > 5_000
}

internal fun MacAddress.matchesAudioOutput(type: Int, address: String?): Boolean =
    (type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP || type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO ||
        type == AudioDeviceInfo.TYPE_BLE_HEADSET) && value.equals(address, ignoreCase = true)

/**
 * Only unsolicited BLE connections wait for Android's audio profiles. A profile or
 * explicit Connect action can open immediately and invalidates the fallback below.
 * One instance belongs to one accessory's observation scope.
 */
internal class NearbyConnection(
    private val scope: CoroutineScope,
    private val read: () -> NearbyReport,
    private val hasLocalAudio: suspend () -> Boolean,
    private val connect: (stillWanted: suspend () -> Boolean) -> Unit,
    private val now: () -> Long = System::currentTimeMillis,
    private val suppressAfterRelease: (lidOpen: Boolean?) -> Boolean = { false },
) {
    private var previous: NearbyReport? = null
    private var timer: Job? = null
    private var opened = false
    private var closedAfterOpening = false

    private fun cancel() {
        timer?.cancel()
        timer = null
    }

    @MainThread fun changed() {
        val state = read()
        val last = previous
        if (state == last) return
        previous = state
        // Observe real closes even while auto-connect is off. Scan gaps have no lid report.
        val released = suppressAfterRelease(state.lidOpen)
        if (state.session != last?.session || !state.enabled || state.connection != ConnectionState.AVAILABLE) {
            cancel()
            opened = false
            closedAfterOpening = false
        }
        // BLE may publish a closing lid before it marks this device AVAILABLE.
        // Consuming the hold must not turn that second event into a new opening.
        if (released && state.lidOpen == false) closedAfterOpening = true
        if (!state.enabled || state.connection != ConnectionState.AVAILABLE) return
        // Headphones do not report a lid. A scan gap is not an observed close.
        val freshOpening = state.lidOpen == true && !opened
        if (freshOpening) {
            opened = true
            closedAfterOpening = false
        } else if (state.lidOpen == false && opened) {
            opened = false
            closedAfterOpening = true
        }
        if (released || !eligible(state)) {
            cancel()
            return
        }
        // Disconnected -> Idle -> Disconnected during the same wait keeps its original deadline.
        if (timer?.isActive == true || !state.canStart(now())) return
        if (!freshOpening && last?.session == state.session && last.canStart(now())) return
        timer = scope.launch {
            delay(3_000)
            val ticket = coroutineContext.job
            fun current(): NearbyReport? = read().takeIf {
                scope.isActive && timer === ticket && it.session == state.session &&
                    eligible(it) && !suppressAfterRelease(null)
            }
            if (current() == null) return@launch
            connect {
                // Recheck after the bond lookup and again after querying Android. Idle alone
                // could mean the accessory was picked up by a different phone.
                when (current()?.activity) {
                    AccessoryState.Disconnected -> true
                    AccessoryState.Idle -> hasLocalAudio() && current() != null
                    else -> false
                }
            }
        }
    }

    private fun eligible(state: NearbyReport) = state.enabled && state.connection == ConnectionState.AVAILABLE &&
        state.outsideCooldown(now()) && !closedAfterOpening && !(opened && state.lidOpen == false) &&
        (state.activity == AccessoryState.Disconnected || state.activity == AccessoryState.Idle)
}
