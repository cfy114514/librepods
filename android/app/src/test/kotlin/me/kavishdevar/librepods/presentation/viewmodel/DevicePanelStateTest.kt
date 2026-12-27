package me.kavishdevar.librepods.presentation.viewmodel

import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import me.kavishdevar.librepods.core.data.audio.MicrophoneState
import me.kavishdevar.librepods.core.data.recording.Recording
import me.kavishdevar.librepods.core.data.recording.RecordingError
import me.kavishdevar.librepods.core.data.recording.RecordingState
import me.kavishdevar.librepods.core.devices.AppleState
import me.kavishdevar.librepods.core.devices.AudioOwnership
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import kotlin.time.Instant
import kotlin.uuid.Uuid

class DevicePanelStateTest {
    @Test fun anOutgoingMeterCannotConsumePacketsFromTheNextTake() = runBlocking {
        val first = Recording(Uuid.random(), File("first.wav"), Instant.fromEpochMilliseconds(1))
        val second = first.copy(uuid = Uuid.random(), file = File("next.wav"))
        val stream = flow {
            emit(AppleState(
                recordingState = RecordingState(true, first),
                microphoneState = MicrophoneState(true, 1)
            ))
            emit(AppleState(
                recordingState = RecordingState(true, second),
                microphoneState = MicrophoneState(true, 2)
            ))
        }
        assertEquals(listOf(1L, 0L), stream.recordingLevels(first).toList().map { it.packetsReceived })
        assertEquals(listOf(0L, 2L), stream.recordingLevels(second).toList().map { it.packetsReceived })
    }

    @Test fun meterTrafficDoesNotInvalidateSettingsButRecordingAndAccessoryChangesDo() = runBlocking {
        val stream = flow {
            val idle = AppleState()
            emit(idle)
            val active = idle.copy(recordingState = RecordingState(isRecording = true))
            for (packet in 1..10_000) {
                emit(active.copy(
                    ownership = AudioOwnership(1L, local = packet < 5_000),
                    microphoneState = MicrophoneState(true, packet.toLong(), durationMs = packet * 50L)
                ))
            }
            emit(idle.copy(recordingState = RecordingState(error = RecordingError.STORAGE)))
        }
        val panels = stream.panelStates().toList()
        assertEquals(4, panels.size)
        assertEquals(listOf(false, true, true, false), panels.map { it.recordingState.isRecording })
        assertEquals(listOf(true, true, false, true), panels.map { it.owns })
        assertEquals(RecordingError.STORAGE, panels.last().recordingState.error)
        assertTrue(panels.none { it.microphoneState.isActive })
        val levels = stream.recordingLevels(null).toList()
        assertEquals(10_002, levels.size)
        assertEquals(10_000L, levels[10_000].packetsReceived)
    }
}
