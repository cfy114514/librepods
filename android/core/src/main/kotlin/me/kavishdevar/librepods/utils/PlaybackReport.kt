package me.kavishdevar.librepods.utils

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import me.kavishdevar.librepods.core.bluetooth.aacp.ConversationLevel
import me.kavishdevar.librepods.core.bluetooth.aacp.types.ControlCommandIdentifier
import me.kavishdevar.librepods.core.devices.AppleState
import me.kavishdevar.librepods.core.devices.AudioOwnership
import me.kavishdevar.librepods.core.devices.ComponentStatus
import me.kavishdevar.librepods.core.devices.DeviceComponent
import me.kavishdevar.librepods.core.devices.DeviceComponentState

enum class EarPresence { NONE, PARTIAL, FULL }

/** A single reported component can be a fully worn headset. It cannot prove both buds are in. */
data class PlaybackReport(
    private val components: Set<DeviceComponentState>,
    val earDetection: Boolean,
    private val speech: Int,
    val ownership: AudioOwnership? = null
) {
    val presence: EarPresence
        get() = when (components.count { it.status == ComponentStatus.IN_EAR }) {
            0 -> EarPresence.NONE
            components.size -> EarPresence.FULL
            else -> EarPresence.PARTIAL
        }

    private fun worn(side: DeviceComponent) =
        components.singleOrNull { it.component == side }?.status == ComponentStatus.IN_EAR

    fun conversationPhase(bothBudsOnly: Boolean): Int {
        // Never suppress a restore. Losing a bud mid-phrase also ends any local adjustment.
        if (!bothBudsOnly || ConversationLevel.finished(speech)) return speech
        return if (worn(DeviceComponent.LEFT) && worn(DeviceComponent.RIGHT)) speech else 0
    }
}

private fun AppleState.enabled(command: ControlCommandIdentifier) =
    (controlStates[command]?.firstOrNull()?.toInt() ?: 1) == 1

/** Keep battery, microphone and heart rate updates out of the main-thread audio controller. */
fun Flow<AppleState>.playbackReports(): Flow<PlaybackReport> = map { state ->
    PlaybackReport(
        state.componentState,
        state.enabled(ControlCommandIdentifier.EAR_DETECTION_CONFIG),
        if (state.enabled(ControlCommandIdentifier.CONVERSATION_DETECT_CONFIG)) state.conversationAwarenessState else 0,
        state.ownership
    )
}.distinctUntilChanged()
