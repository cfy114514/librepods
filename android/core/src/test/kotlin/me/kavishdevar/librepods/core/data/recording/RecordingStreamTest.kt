package me.kavishdevar.librepods.core.data.recording

import java.io.File
import kotlin.time.Clock
import kotlin.uuid.Uuid
import kotlinx.coroutines.runBlocking
import me.kavishdevar.librepods.core.data.audio.MicrophoneFrame
import me.kavishdevar.librepods.core.data.audio.MicrophoneState
import org.junit.Assert.*
import org.junit.Test

class RecordingStreamTest {
    private val published = mutableListOf<Pair<RecordingState, MicrophoneState>>()
    private fun stream(capacity: Int = 4) = RecordingStream(capacity) { state, mic -> published += state to mic }
    private fun recording() = Recording(Uuid.random(), File("clip.wav"), Clock.System.now())
    private fun frame(value: Int) = MicrophoneFrame(value.toUInt(), byteArrayOf(value.toByte()))
    private fun RecordingStream.start(session: Long): RecordingInput {
        val input = checkNotNull(reserve(recording(), session))
        assertTrue(accept(input, true))
        return input
    }

    @Test fun refusedRequestIsNeverPublishedAsRecording() {
        val stream = stream()
        val reserved = stream.reserve(recording(), 3)!!
        assertTrue(stream.busy)
        stream.frame(frame(1))
        assertFalse(stream.accept(reserved, false))
        assertFalse(stream.busy)
        assertTrue(stream.inputs.tryReceive().isFailure)
        assertTrue(reserved.frames.tryReceive().isClosed)
        assertEquals(RecordingError.START, published.single().first.error)
        assertFalse(published.single().first.isRecording)
    }

    @Test fun stopDrainsQueuedFramesAndWaitsForFileFinalization() = runBlocking {
        val stream = stream(2)
        val take = stream.reserve(recording(), 4)!!
        stream.frame(frame(1))
        assertTrue(stream.accept(take, true))
        stream.frame(frame(2))
        assertSame(take, stream.stop(take.recording.uuid.toString(), 4))
        stream.frame(frame(3))
        assertTrue(published.last().first.finishing)
        assertTrue(stream.busy)
        assertNull(stream.reserve(recording(), 5))
        val input = stream.inputs.receive()
        assertEquals(1u, input.frames.receive().timestamp)
        assertEquals(2u, input.frames.receive().timestamp)
        assertTrue(input.frames.receiveCatching().isClosed)
        stream.complete(take)
        assertFalse(stream.busy)
        assertEquals(RecordingState(), published.last().first)
    }

    @Test fun queueOverflowEndsOnlyTheAffectedTakeAndReportsDataLoss() = runBlocking {
        val stream = stream(1)
        val take = stream.start(5)
        stream.frame(frame(1))
        stream.frame(frame(2))
        assertEquals(1u, take.frames.receive().timestamp)
        assertTrue(take.frames.receiveCatching().isClosed)
        stream.complete(take)
        assertEquals(RecordingError.OVERFLOW, published.last().first.error)
    }

    @Test fun replacementRejectsStaleStopsAndCompletionEvenAfterReconnect() = runBlocking {
        val stream = stream()
        val old = stream.start(8)
        assertSame(old, stream.inputs.receive())
        stream.disconnected()
        assertTrue(old.frames.receiveCatching().isClosed)
        val current = stream.start(9)
        assertNull(stream.stop(old.recording.uuid.toString(), 9))
        assertNull(stream.stop(current.recording.uuid.toString(), 8))
        stream.progress(old, MicrophoneState(isActive = true))
        stream.complete(old, RecordingError.DECODE)
        assertEquals(current.recording, published.last().first.recording)
        assertFalse(published.last().second.isActive)
        stream.frame(frame(5))
        assertEquals(5u, current.frames.receive().timestamp)
    }

    @Test fun oldNotificationCannotStopANewTakeOnTheSameDevice() = runBlocking {
        val stream = stream()
        val first = stream.start(2)
        stream.inputs.receive()
        stream.stop(first.recording.uuid.toString(), 2)
        stream.complete(first)
        val next = stream.start(2)
        assertNull(stream.stop(first.recording.uuid.toString(), 2))
        assertNotNull(stream.stop(next.recording.uuid.toString(), 2))
    }

    @Test fun simultaneousPairsHaveIndependentAudioAndLifetimes() = runBlocking {
        val left = stream()
        val right = stream()
        val a = left.start(10)
        val b = right.start(11)
        left.frame(frame(1))
        right.frame(frame(2))
        left.disconnected()
        right.frame(frame(3))
        assertEquals(1u, a.frames.receive().timestamp)
        assertTrue(a.frames.receiveCatching().isClosed)
        assertEquals(2u, b.frames.receive().timestamp)
        assertEquals(3u, b.frames.receive().timestamp)
    }
}
