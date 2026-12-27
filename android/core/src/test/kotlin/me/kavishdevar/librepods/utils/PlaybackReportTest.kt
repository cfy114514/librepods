package me.kavishdevar.librepods.utils

import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.cbor.Cbor
import me.kavishdevar.librepods.core.bluetooth.aacp.packet.EarDetectionResponsePacket
import me.kavishdevar.librepods.core.bluetooth.aacp.types.ControlCommandIdentifier
import me.kavishdevar.librepods.core.data.heartrate.HeartRateSample
import kotlin.time.Instant
import me.kavishdevar.librepods.core.devices.AirPodsModel
import me.kavishdevar.librepods.core.devices.AirPodsSpecs
import me.kavishdevar.librepods.core.devices.AppleSettings
import me.kavishdevar.librepods.core.devices.AppleState
import me.kavishdevar.librepods.core.devices.ComponentStatus
import me.kavishdevar.librepods.core.devices.DeviceComponent
import me.kavishdevar.librepods.core.devices.DeviceComponentState
import org.junit.Assert.*
import org.junit.Test

class PlaybackReportTest {
    private val left = DeviceComponentState(DeviceComponent.LEFT, ComponentStatus.IN_EAR)
    private val right = DeviceComponentState(DeviceComponent.RIGHT, ComponentStatus.IN_EAR)
    private val headset = DeviceComponentState(DeviceComponent.HEADSET, ComponentStatus.IN_EAR)

    @Test fun onlyTwoExplicitInEarReportsCanStartWhenOptedIn() {
        for (primary in ComponentStatus.entries) for (secondary in ComponentStatus.entries) {
            for (leftPrimary in listOf(true, false)) {
                val bytes = ByteArray(6) + primary.toAirPodsByte() + secondary.toAirPodsByte()
                val components = EarDetectionResponsePacket.parse(bytes, leftPrimary).componentStates
                val both = primary == ComponentStatus.IN_EAR && secondary == ComponentStatus.IN_EAR
                for (phase in 0..9) {
                    val report = PlaybackReport(components, true, phase)
                    assertEquals(phase, report.conversationPhase(false))
                    assertEquals(if (both || phase == 3 || phase >= 6) phase else 0, report.conversationPhase(true))
                }
            }
        }
    }

    @Test fun oneComponentIsNotTwoAndConflictingReportsCannotEnableDucking() {
        for (parts in listOf(emptySet(), setOf(headset), setOf(left), setOf(right), setOf(left, headset),
            setOf(left, right, right.copy(status = ComponentStatus.OUT_OF_EAR)))) {
            val report = PlaybackReport(parts, true, 1)
            assertEquals(0, report.conversationPhase(true))
            assertEquals(1, report.conversationPhase(false))
        }
        assertEquals(EarPresence.FULL, PlaybackReport(setOf(headset), true, 1).presence)
        assertEquals(EarPresence.PARTIAL, PlaybackReport(setOf(left, right.copy(status = ComponentStatus.IN_CASE)),
            true, 2).presence)
        assertEquals(EarPresence.NONE, PlaybackReport(emptySet(), false, 0).presence)
    }

    @Test fun speakingWhileRemovingABudRestoresEvenBeforeTheEndReport() = runBlocking {
        val both = AppleState(componentState = setOf(left, right), conversationAwarenessState = 2)
        val single = both.copy(componentState = setOf(left))
        val reports = flowOf(both, single, both, single, single.copy(conversationAwarenessState = 7))
            .playbackReports().toList()
        assertEquals(listOf(2, 0, 2, 0, 7), reports.map { it.conversationPhase(true) })
        assertEquals(listOf(2, 2, 2, 2, 7), reports.map { it.conversationPhase(false) })
    }

    @Test fun firmwareControlsRemainIndependentOfTheLocalCondition() = runBlocking {
        val state = AppleState(componentState = setOf(left, right), conversationAwarenessState = 3)
        val ear = ControlCommandIdentifier.EAR_DETECTION_CONFIG
        val speech = ControlCommandIdentifier.CONVERSATION_DETECT_CONFIG
        val reports = flowOf(state,
            state.copy(controlStates = mapOf(ear to byteArrayOf(0))),
            state.copy(controlStates = mapOf(speech to byteArrayOf(0))),
            state.copy(controlStates = mapOf(speech to byteArrayOf(1)))
        ).playbackReports().toList()
        assertEquals(listOf(3, 3, 0, 3), reports.map { it.conversationPhase(true) })
        assertEquals(listOf(true, false, true, true), reports.map { it.earDetection })
    }

    @Test fun heartRateUpdatesDoNotReachThePlaybackController() = runBlocking {
        val state = AppleState(componentState = setOf(left, right))
        val reports = flow {
            repeat(10_000) { index ->
                emit(state.copy(
                    conversationAwarenessState = if (index < 5_000) 1 else 7,
                    currentHeartRate = HeartRateSample(85, Instant.fromEpochMilliseconds(index.toLong()))
                ))
            }
        }.playbackReports().toList()
        assertEquals(listOf(1, 7), reports.map { it.conversationPhase(true) })
    }

    @OptIn(ExperimentalSerializationApi::class)
    @Test fun olderSettingsUseTheOriginalBehaviorAndHeadsetsHaveNoBudsSwitch() {
        val old = Cbor.decodeFromByteArray(AppleSettings.serializer(), byteArrayOf(0xa0.toByte()))
        assertFalse(old.conversationAwarenessBothBudsOnly)
        val chosen = old.copy(conversationAwarenessBothBudsOnly = true)
        val bytes = Cbor.encodeToByteArray(AppleSettings.serializer(), chosen)
        assertEquals(chosen, Cbor.decodeFromByteArray(AppleSettings.serializer(), bytes))
        assertTrue(AirPodsSpecs.getSpec(AirPodsModel.AIRPODS_PRO_3).hasSeparateEarbuds)
        assertTrue(AirPodsSpecs.getSpec(AirPodsModel.AIRPODS_4_ANC).hasSeparateEarbuds)
        for (model in listOf(AirPodsModel.UNKNOWN, AirPodsModel.AIRPODS_MAX_LIGHTNING,
            AirPodsModel.AIRPODS_MAX_USBC, AirPodsModel.AIRPODS_MAX_2)) {
            assertFalse(AirPodsSpecs.getSpec(model).hasSeparateEarbuds)
        }
    }
}
