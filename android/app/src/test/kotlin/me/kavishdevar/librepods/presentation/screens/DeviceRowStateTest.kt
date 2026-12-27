package me.kavishdevar.librepods.presentation.screens

import kotlin.time.Instant
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import me.kavishdevar.librepods.core.bluetooth.aacp.types.ControlCommandIdentifier
import me.kavishdevar.librepods.core.data.apple.BuddyState
import me.kavishdevar.librepods.core.data.heartrate.HeartRateSample
import me.kavishdevar.librepods.core.devices.AppleState
import me.kavishdevar.librepods.core.devices.Battery
import me.kavishdevar.librepods.core.devices.BatteryComponent
import me.kavishdevar.librepods.core.devices.BatterySource
import me.kavishdevar.librepods.core.devices.BatteryStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DeviceRowStateTest {
    @Test fun theSummaryRequiresAnActiveValidHeartRate() {
        val sample = HeartRateSample(123, Instant.fromEpochMilliseconds(1_700_000_000_000))
        val state = AppleState(currentHeartRate = sample)
        assertEquals(null, state.deviceRowState().bpm)
        assertEquals(null, state.copy(hrmState = BuddyState.WAITING).deviceRowState().bpm)
        val live = state.copy(hrmState = BuddyState.ACTIVE)
        assertEquals(123, live.deviceRowState().bpm)
        for (invalid in listOf(0, 255)) {
            assertEquals(null, live.copy(currentHeartRate = sample.copy(bpm = invalid)).deviceRowState().bpm)
        }
    }

    @Test fun onlyChangesThatCanBeDisplayedReachTheDeviceList() = runBlocking {
        val battery = Battery(BatteryComponent.HEADSET, 84, BatteryStatus.CHARGING, BatterySource.AACP, 4L)
        val values = flow {
            var state = AppleState()
            repeat(10_000) { index ->
                if (index == 1_000) state = state.copy(battery = setOf(battery))
                if (index == 2_000) state = state.copy(controlStates = mapOf(
                    ControlCommandIdentifier.LISTENING_MODE to byteArrayOf(4),
                    ControlCommandIdentifier.AUTO_ANC_STRENGTH to byteArrayOf(72),
                    ControlCommandIdentifier.ALLOW_OFF_OPTION to byteArrayOf(1)
                ))
                if (index == 4_000) state = state.copy(controlStates = state.controlStates +
                    (ControlCommandIdentifier.CONVERSATION_DETECT_CONFIG to byteArrayOf(1)))
                if (index >= 6_000) state = state.copy(
                    hrmState = BuddyState.ACTIVE,
                    currentHeartRate = HeartRateSample(63, Instant.fromEpochMilliseconds(index.toLong()))
                )
                emit(state.copy(lastDisconnected = index.toLong()))
            }
        }.deviceRowStates().toList()

        assertEquals(5, values.size)
        assertEquals(0, values.first().mode)
        assertEquals(setOf(battery), values[1].battery)
        assertEquals(4, values[2].mode)
        assertEquals(72, values[2].adaptiveStrength)
        assertTrue(values[2].allowOff)
        assertFalse(values[2].conversationEnabled)
        assertTrue(values[3].conversationEnabled)
        assertEquals(63, values.last().bpm)
    }

    @Test fun repeatedTimestampsDoNotRefreshTheListUntilAVisibleChangeArrives() = runBlocking {
        val left = Battery(BatteryComponent.LEFT, 83, BatteryStatus.CHARGING, BatterySource.AACP, 0L)
        val right = left.copy(component = BatteryComponent.RIGHT, level = 85)
        val readings = flow {
            repeat(10_000) { index ->
                val first = left.copy(timestamp = index.toLong())
                val second = right.copy(timestamp = index.toLong())
                emit(AppleState(battery = if (index % 2 == 0) setOf(first, second) else setOf(second, first)))
            }
        }
        assertEquals(1, readings.deviceRowStates().toList().size)
        val debug = readings.deviceRowStates(debug = true).toList()
        assertEquals(10_000, debug.size)
        assertTrue(debug.last().battery.all { it.timestamp == 9_999L })
        val changes = flow {
            emit(AppleState(battery = setOf(left, right)))
            val charged = left.copy(status = BatteryStatus.NOT_CHARGING)
            emit(AppleState(battery = setOf(charged, right)))
            emit(AppleState(battery = setOf(charged, right.copy(level = 80))))
            emit(AppleState(battery = setOf(charged)))
            emit(AppleState())
        }.deviceRowStates().toList()
        assertEquals(5, changes.size)
        assertTrue(changes.last().battery.isEmpty())

        val controls = flow {
            repeat(3) { i ->
                emit(AppleState(
                    battery = setOf(left.copy(timestamp = i.toLong())),
                    controlStates = mapOf(ControlCommandIdentifier.LISTENING_MODE to byteArrayOf((i + 1).toByte()))
                ))
            }
        }.deviceRowStates().toList()
        assertEquals(listOf(1, 2, 3), controls.map { it.mode })
    }

    @Test fun emptyControlBytesCannotInventASelectedModeOrEnabledFeature() {
        val row = AppleState(controlStates = ControlCommandIdentifier.entries.associateWith { byteArrayOf() })
            .deviceRowState()
        assertEquals(0, row.mode)
        assertFalse(row.allowOff)
        assertFalse(row.conversationEnabled)
    }
}
