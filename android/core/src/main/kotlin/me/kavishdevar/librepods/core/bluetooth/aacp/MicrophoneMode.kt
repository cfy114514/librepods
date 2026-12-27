package me.kavishdevar.librepods.core.bluetooth.aacp

import me.kavishdevar.librepods.core.bluetooth.aacp.types.ControlCommand
import me.kavishdevar.librepods.core.bluetooth.aacp.types.ControlCommandIdentifier
import me.kavishdevar.librepods.core.devices.AppleState

enum class MicrophoneMode(val value: Byte) {
    AUTOMATIC(0), RIGHT(1), LEFT(2);

    fun command() = ControlCommand(ControlCommandIdentifier.MIC_MODE, byteArrayOf(value))

    companion object {
        // The packet parser strips padding, but retains a single zero for Automatic.
        fun from(command: ControlCommand): MicrophoneMode? {
            if (command.identifier != ControlCommandIdentifier.MIC_MODE) return null
            val raw = command.value.singleOrNull() ?: return null
            return entries.firstOrNull { it.value == raw }
        }
    }
}

/** A cached control byte or an outbound command is not a live selection. */
data class MicrophoneReport(val session: Long, val mode: MicrophoneMode)

fun AppleState.microphoneMode(session: Long?) = microphoneReport?.takeIf { it.session == session }?.mode

internal fun AppleState.canSelectMicrophone(
    session: Long, previous: MicrophoneMode?, choice: MicrophoneMode
) = previous != choice && microphoneMode(session) == previous
