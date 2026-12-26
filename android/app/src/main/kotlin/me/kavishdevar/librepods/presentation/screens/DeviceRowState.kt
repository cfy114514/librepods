package me.kavishdevar.librepods.presentation.screens

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import me.kavishdevar.librepods.core.bluetooth.aacp.types.ControlCommandIdentifier
import me.kavishdevar.librepods.core.devices.AppleState
import me.kavishdevar.librepods.core.devices.Battery

/** Keep recording counters, microphone packets and motion events out of the list's UI state. */
internal data class DeviceRowState(
    val battery: Set<Battery>,
    val allowOff: Boolean,
    val mode: Int,
    val adaptiveStrength: Int,
    val conversationEnabled: Boolean,
    val bpm: Int?
)

internal fun AppleState.deviceRowState(): DeviceRowState {
    fun first(id: ControlCommandIdentifier) = controlStates[id]?.firstOrNull()?.toInt()
    return DeviceRowState(
        battery = battery,
        allowOff = first(ControlCommandIdentifier.ALLOW_OFF_OPTION) == 1,
        mode = first(ControlCommandIdentifier.LISTENING_MODE) ?: 0,
        adaptiveStrength = first(ControlCommandIdentifier.AUTO_ANC_STRENGTH)?.coerceIn(0, 100) ?: 50,
        conversationEnabled = first(ControlCommandIdentifier.CONVERSATION_DETECT_CONFIG) == 1,
        bpm = currentHeartRate?.bpm
    )
}

internal fun Flow<AppleState>.deviceRowStates() = map { it.deviceRowState() }.distinctUntilChanged()
