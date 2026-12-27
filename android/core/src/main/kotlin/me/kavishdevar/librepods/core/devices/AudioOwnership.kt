package me.kavishdevar.librepods.core.devices

import me.kavishdevar.librepods.core.bluetooth.aacp.MicrophoneMode
import me.kavishdevar.librepods.core.bluetooth.aacp.MicrophoneReport
import me.kavishdevar.librepods.core.bluetooth.aacp.types.ControlCommand
import me.kavishdevar.librepods.core.bluetooth.aacp.types.ControlCommandIdentifier

/** Live reports only. A cached control value is not evidence that this host owned the audio. */
data class AudioOwnership(val session: Long, val local: Boolean, val lostAt: Long? = null)

internal fun AppleState.withControl(command: ControlCommand, session: Long, receivedAt: Long): AppleState {
    if (command.identifier == ControlCommandIdentifier.MIC_MODE) {
        val mode = MicrophoneMode.from(command) ?: return this
        return copy(
            controlStates = controlStates + (command.identifier to command.value),
            microphoneReport = MicrophoneReport(session, mode)
        )
    }
    val next = if (command.identifier == ControlCommandIdentifier.OWNS_CONNECTION) {
        // The packet parser already removed zero padding. Reject unknown flags and extra data.
        val local = when (command.value.singleOrNull()?.toInt()) {
            0 -> false
            1 -> true
            else -> return this
        }
        val previous = ownership?.takeIf { it.session == session }
        if (previous?.local == local) return this
        val loss = if (previous?.local == true && !local) receivedAt else null
        AudioOwnership(session, local, loss)
    } else ownership
    return copy(controlStates = controlStates + (command.identifier to command.value), ownership = next)
}
