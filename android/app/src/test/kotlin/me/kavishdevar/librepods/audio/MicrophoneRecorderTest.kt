package me.kavishdevar.librepods.audio

import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import me.kavishdevar.librepods.core.data.audio.MicrophoneFrame
import me.kavishdevar.librepods.core.data.audio.MicrophoneState
import me.kavishdevar.librepods.core.data.recording.RecordingError
import me.kavishdevar.librepods.repository.RecordingRepository
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class MicrophoneRecorderTest {
    @get:Rule val temp = TemporaryFolder()
    private val folder get() = temp.root
    private val out get() = File(folder, "clip.wav")

    private fun frames(vararg data: ByteArray) = Channel<MicrophoneFrame>(Channel.UNLIMITED).apply {
        data.forEachIndexed { i, bytes -> trySend(MicrophoneFrame(i.toUInt(), bytes)).getOrThrow() }
        close()
    }

    private open class FakeDecoder(val sink: PcmSink) : AudioDecoder {
        var closed = false
        override fun decode(accessUnit: ByteArray) = sink(accessUnit, 16_000, 1)
        override fun finish() {}
        override fun close() { closed = true }
    }

    @Test fun writesLittleEndianHeaderActualOutputRateAndDelayedCodecSamples() = runBlocking {
        val states = mutableListOf<MicrophoneState>()
        lateinit var codec: FakeDecoder
        val recorder = MicrophoneRecorder { sink ->
            object : FakeDecoder(sink) {
                override fun finish() = sink(byteArrayOf(7, 8), 16_000, 1)
            }.also { codec = it }
        }
        val problem = recorder.record(frames(ByteArray(3_200), ByteArray(1_600)), out) {
            assertFalse("Only finalized files should be visible", out.exists())
            states.add(it)
        }
        assertNull(problem)
        assertTrue(codec.closed)
        assertEquals(listOf(100L, 150L), states.map { it.durationMs })
        assertEquals(listOf(1L, 2L), states.map { it.packetsReceived })
        val bytes = out.readBytes()
        val header = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        assertEquals("RIFF", bytes.decodeToString(0, 4))
        assertEquals(bytes.size - 8, header.getInt(4))
        assertEquals("WAVEfmt ", bytes.decodeToString(8, 16))
        assertEquals(1, header.getShort(20).toInt())
        assertEquals(1, header.getShort(22).toInt())
        assertEquals(16_000, header.getInt(24))
        assertEquals(32_000, header.getInt(28))
        assertEquals(2, header.getShort(32).toInt())
        assertEquals(16, header.getShort(34).toInt())
        assertEquals("data", bytes.decodeToString(36, 40))
        assertEquals(4802, header.getInt(40))
        assertArrayEquals(byteArrayOf(7, 8), bytes.copyOfRange(bytes.size - 2, bytes.size))
        assertEquals(listOf(out), folder.listFiles()!!.toList())
    }

    @Test fun noFramesOrTimeoutDoesNotOpenCodecOrPublishAnEmptyFile() = runBlocking {
        val recorder = MicrophoneRecorder(50) { error("No codec expected") }
        assertEquals(RecordingError.NO_AUDIO, recorder.record(frames(), out) {})
        assertEquals(RecordingError.NO_AUDIO, recorder.record(Channel(), out) {})
        assertEquals(0, folder.listFiles()!!.size)
    }

    @Test fun serviceCancellationFinalizesPlayableSamplesAndReleasesTheCodec() = runBlocking {
        val input = Channel<MicrophoneFrame>(1)
        input.send(MicrophoneFrame(0u, ByteArray(320)))
        lateinit var codec: FakeDecoder
        val recorder = MicrophoneRecorder { FakeDecoder(it).also { c -> codec = c } }
        val writing = CompletableDeferred<Unit>()
        val job = launch { recorder.record(input, out) { writing.complete(Unit) } }
        withTimeout(2_000) { writing.await() }
        job.cancelAndJoin()
        assertTrue(codec.closed)
        assertEquals(364L, out.length())
        val bytes = out.readBytes()
        assertEquals(320, ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).getInt(40))
    }

    @Test fun badFrameIsNotWrittenAndFormerSamplesAreKept() = runBlocking {
        val recorder = MicrophoneRecorder(decoder = ::FakeDecoder)
        val issue = recorder.record(frames(byteArrayOf(5, 6), byteArrayOf(1)), out) {}
        assertEquals(RecordingError.DECODE, issue)
        assertEquals(46L, out.length())
        assertArrayEquals(byteArrayOf(5, 6), out.readBytes().copyOfRange(44, 46))
    }

    @Test fun unwritableOutputAndFilenameCollisionDoNotReplaceExistingAudio() = runBlocking {
        val recorder = MicrophoneRecorder(decoder = ::FakeDecoder)
        out.writeText("previous recording")
        assertEquals(RecordingError.STORAGE, recorder.record(frames(ByteArray(8)), File(out, "no.wav")) {})
        assertEquals(RecordingError.STORAGE, recorder.record(frames(ByteArray(8)), out) {})
        assertEquals("previous recording", out.readText())
        assertEquals(1, folder.listFiles()!!.size)
    }

    @Test fun wavWriterTruncatesOldContentsAndClosesExactlyOnce() {
        out.writeBytes(ByteArray(12_000))
        val writer = WavWriter(out, 48_000, 2)
        writer.write(ByteArray(1920))
        assertEquals(10L, writer.durationMs)
        writer.close()
        writer.close()
        assertThrows(IllegalStateException::class.java) { writer.write(ByteArray(8)) }
        assertEquals(1964L, out.length())
    }

    @Test fun listSkipsTempEmptyForeignAndMalformedEntries() {
        val repository = RecordingRepository(folder)
        val recording = repository.createRecording()
        assertFalse(recording.file.exists())
        recording.file.writeBytes(ByteArray(50))
        repository.createRecording().file.createNewFile()
        File(folder, "broken.wav").writeBytes(ByteArray(64))
        File(folder, "unfinished.part").writeBytes(ByteArray(64))
        File(folder, "directory.wav").mkdir()
        val entry = repository.recordings().single()
        assertEquals(recording.uuid, entry.uuid)
        assertEquals(recording.createdAt.toEpochMilliseconds(), entry.createdAt.toEpochMilliseconds())
    }
}
