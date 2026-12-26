package me.kavishdevar.librepods.data

import kotlinx.serialization.Serializable
import me.kavishdevar.librepods.core.bluetooth.aacp.types.ControlCommandIdentifier
import me.kavishdevar.librepods.core.devices.AppleState

/** Firmware assigns one action to a single press and the other to a double press. */
@Serializable
enum class CallAction {
    MUTE, HANG_UP;

    val other get() = if (this == MUTE) HANG_UP else MUTE

    fun singlePressCommand() = byteArrayOf(0, if (this == MUTE) 3 else 2)
}

val AppleState.singleCallPress: CallAction?
    get() = when (controlStates[ControlCommandIdentifier.CALL_MANAGEMENT_CONFIG]?.getOrNull(1)?.toInt()) {
        3 -> CallAction.MUTE
        2 -> CallAction.HANG_UP
        else -> null
    }
