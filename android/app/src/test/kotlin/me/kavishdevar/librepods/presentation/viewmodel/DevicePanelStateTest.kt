package me.kavishdevar.librepods.presentation.viewmodel

import java.io.File
import kotlin.time.Instant
import kotlin.uuid.Uuid
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout
import me.kavishdevar.librepods.bluetooth.ControlReplayFixture
import me.kavishdevar.librepods.bluetooth.ControlReplayFixture.Link
import me.kavishdevar.librepods.core.data.audio.MicrophoneState
import me.kavishdevar.librepods.core.data.recording.Recording
import org.junit.Assert.*
import org.junit.Test

class DevicePanelStateTest : ControlReplayFixture() {
    private fun take() = Recording(Uuid.random(), File("meter.wav"), Instant.fromEpochMilliseconds(1))

    @Test fun anOutgoingMeterCannotConsumePacketsFromTheNextTake() = withQuietControls { retry ->
        assertTrue(aacp.startRecording(take(), retry.session))
        val old = aacp.recordingInputs.receive()
        val previous = state.value.recordingState.levels
        aacp.recordingProgress(old, MicrophoneState(true, 1))
        assertEquals(1L, previous.value.packetsReceived)
        assertTrue(linkLost(aacp.linkId))
        assertFalse(previous.value.isActive)

        assertTrue(connect(aacp.sessionId))
        assertTrue(aacp.startRecording(take(), aacp.sessionId))
        val current = aacp.recordingInputs.receive()
        val next = state.value.recordingState.levels
        aacp.recordingProgress(current, MicrophoneState(true, 2))
        aacp.recordingProgress(old, MicrophoneState(true, 3))
        assertFalse(previous.value.isActive)
        assertEquals(2L, next.value.packetsReceived)
    }

    @Test fun onlyRecordingAndAccessoryChangesReachTheWholeDevice() = withQuietControls { retry ->
        coroutineScope {
            var publications = 0
            // Observe synchronously so StateFlow conflation cannot hide redundant work.
            val listener = launch(Dispatchers.Unconfined) { state.collect { publications++ } }
            try {
                assertTrue(aacp.startRecording(take(), retry.session))
                val input = aacp.recordingInputs.receive()
                val started = state.value
                assertEquals(2, publications)
                repeat(10_000) { i ->
                    aacp.recordingProgress(input, MicrophoneState(true, i + 1L, durationMs = (i + 1L) * 50))
                }
                assertEquals(2, publications)
                assertSame(started, state.value)
                assertEquals(500_000L, started.recordingState.levels.value.durationMs)
                Link.incoming.add(byteArrayOf(4, 0, 4, 0, 9, 0, 6, 0, 0, 0, 0))
                withTimeout(4_000) { state.first { !it.owns } }
                assertTrue(state.value.recordingState.isRecording)
                assertSame(started.recordingState.levels, state.value.recordingState.levels)
                assertTrue(linkLost(aacp.linkId))
                assertFalse(state.value.recordingState.isRecording)
                assertFalse(started.recordingState.levels.value.isActive)
            } finally {
                listener.cancel()
            }
        }
    }
}
