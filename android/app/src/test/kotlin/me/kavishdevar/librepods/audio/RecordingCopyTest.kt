package me.kavishdevar.librepods.audio

import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.OutputStream
import java.nio.file.Files
import kotlin.math.PI
import kotlin.math.log10
import kotlin.math.sin
import kotlin.random.Random
import kotlinx.coroutines.CancellationException
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class RecordingCopyTest {
    @get:Rule val temp = TemporaryFolder()
    private val rates = listOf(8_000, 16_000, 24_000, 44_100, 48_000, 64_000, 96_000, 192_000)

    private fun take(rate: Int, channels: Int, pcm: ByteArray): File {
        val file = temp.newFile()
        WavWriter(file, rate, channels).use { it.write(pcm) }
        return file
    }

    private fun copy(file: File, mode: RecordingCopyMode): ByteArray {
        val output = ByteArrayOutputStream()
        val progress = mutableListOf<Int>()
        writeRecordingCopy(file, file.length(), mode, { output }, progress = { progress.add(it) })
        assertTrue(progress.size in 1..100)
        assertEquals(100, progress.last())
        assertTrue(progress.zipWithNext().all { (a, b) -> a < b })
        return output.toByteArray()
    }

    @Test fun copyKeepsAllFramesAndHeaderFieldsAndNeverEditsTheSource() {
        val random = Random(414)
        for (rate in rates) for (channels in 1..2) {
            val file = take(rate, channels, random.nextBytes((rate + 251) * channels * 2))
            val original = file.readBytes()
            for (mode in RecordingCopyMode.entries) {
                val result = copy(file, mode)
                assertEquals(original.size, result.size)
                assertArrayEquals(original.copyOf(WAV_HEADER_BYTES), result.copyOf(WAV_HEADER_BYTES))
                if (mode == RecordingCopyMode.ORIGINAL) assertArrayEquals(original, result)
                assertArrayEquals(original, file.readBytes())
            }
        }
    }

    @Test fun lowCutRejectsRumbleAndPassesTheSpeechBandAtEveryRate() {
        for (rate in rates) {
            val pcm = ByteArray(rate * 4)
            repeat(rate) { i ->
                val phase = 2 * PI * i / rate
                pcm.setSample(i * 4, 6000 * sin(phase * 30))
                pcm.setSample(i * 4 + 2, 6000 * sin(phase * 1000))
            }
            val result = copy(take(rate, 2, pcm), RecordingCopyMode.LOW_CUT)
            fun power(data: ByteArray, start: Int): Double {
                var sum = 0.0
                for (i in rate / 10 until rate) {
                    val sample = data.sample(start + i * 4).toDouble()
                    sum += sample * sample
                }
                return sum
            }
            val rumble = 10 * log10(power(result, 44) / power(pcm, 0))
            val tone = 10 * log10(power(result, 46) / power(pcm, 2))
            val report = "rate=$rate rumble dB=$rumble tone dB=$tone"
            println(report)
            assertTrue(report, rumble < -17.8)
            assertTrue(report, tone in -0.02..0.02)
        }
    }

    @Test fun silentAndSingleFrameCopiesAreValid() {
        for (mode in RecordingCopyMode.entries) for (frames in listOf(1, 2, 8191, 8192, 8193, 128_123)) {
            val file = take(64_000, 2, ByteArray(4 * frames))
            assertArrayEquals(file.readBytes(), copy(file, mode))
        }
    }

    @Test fun firstFramePeaksDoNotTurnIntoABaselineStep() {
        val rate = 64_000
        val pcm = ByteArray(rate * 4)
        pcm.setSample(0, 27000.0)
        repeat(rate) { pcm.setSample(4 * it + 2, -700.0) }
        for (mode in listOf(RecordingCopyMode.LOW_CUT, RecordingCopyMode.DENOISE)) {
            val output = copy(take(rate, 2, pcm), mode)
            assertTrue(output.sample(WAV_HEADER_BYTES) > 26000)
            assertTrue(kotlin.math.abs(output.sample(WAV_HEADER_BYTES + 4)) < 500)
            repeat(rate) { assertEquals(0, output.sample(WAV_HEADER_BYTES + it * 4 + 2)) }
        }
    }

    @Test fun clipsShorterThanOneLowCutPeriodKeepTheirOriginalSamples() {
        val pcm = Random(99).nextBytes(400)
        for (mode in RecordingCopyMode.entries) {
            val file = take(64_000, 2, pcm)
            assertArrayEquals(file.readBytes(), copy(file, mode))
        }
    }

    @Test fun cancellationWhileClosingProviderNeverReportsSuccessfulCompletion() {
        val file = take(24_000, 1, ByteArray(24_000))
        var cancelled = false
        val sink = object : ByteArrayOutputStream() {
            override fun close() { cancelled = true }
        }
        assertThrows(CancellationException::class.java) {
            writeRecordingCopy(
                file, file.length(), RecordingCopyMode.ORIGINAL, { sink },
                checkActive = { if (cancelled) throw CancellationException() },
                progress = { assertTrue(it < 100) }
            )
        }
    }

    @Test fun rejectsShortChangedAndNonPcmFilesBeforeOpeningTheOutput() {
        val file = take(64_000, 1, ByteArray(16_000))
        val size = file.length()
        fun fails(source: File = file, expected: Long = size) {
            assertThrows(IOException::class.java) {
                writeRecordingCopy(source, expected, RecordingCopyMode.ORIGINAL, { error("Never open the output") })
            }
        }
        fails(expected = size + 1)
        val link = File(temp.root, "link.wav")
        Files.createSymbolicLink(link.toPath(), file.toPath())
        fails(link)
        val valid = file.readBytes()
        for (index in 0 until WAV_HEADER_BYTES) {
            file.writeBytes(valid.copyOf().apply { this[index] = (this[index].toInt() xor 1).toByte() })
            fails()
        }
        file.writeBytes(valid.copyOf(6))
        fails(expected = 6)
        assertTrue(file.delete())
        fails()
    }

    @Test fun aFailedWriteOrCloseNeverSignalsSuccess() {
        val file = take(24_000, 1, ByteArray(200_000))
        val original = file.readBytes()
        for (onClose in listOf(false, true)) {
            val events = mutableListOf<Int>()
            val destination = object : OutputStream() {
                override fun write(b: Int) {
                    if (!onClose) throw IOException("full")
                }
                override fun close() {
                    if (onClose) throw IOException("lost provider")
                }
            }
            assertThrows(IOException::class.java) {
                writeRecordingCopy(file, file.length(), RecordingCopyMode.LOW_CUT, { destination }, progress = { events.add(it) })
            }
            assertFalse(100 in events)
            assertArrayEquals(original, file.readBytes())
        }
    }

    @Test fun failedBatchesAreNeverReplayedWhenTheDestinationCloses() {
        val file = take(64_000, 1, ByteArray(200_000))
        var writes = 0
        var closed = false
        val destination = object : OutputStream() {
            override fun write(b: Int) = error("Unbuffered write")
            override fun write(b: ByteArray, off: Int, len: Int) {
                writes++
                throw IOException("Storage full after a partial write")
            }
            override fun close() { closed = true }
        }
        assertThrows(IOException::class.java) {
            writeRecordingCopy(file, file.length(), RecordingCopyMode.ORIGINAL, { destination })
        }
        assertEquals(1, writes)
        assertTrue(closed)
    }

    @Test fun cancellationDuringAnalysisOrWritingStopsBeforeCompletion() {
        val file = take(64_000, 1, ByteArray(512_000))
        val original = file.readBytes()
        for (limit in listOf(1, 10, 180)) {
            var checks = 0
            var closed = false
            var opened = false
            val destination = object : ByteArrayOutputStream() {
                override fun close() { closed = true }
            }
            assertThrows(CancellationException::class.java) {
                writeRecordingCopy(file, file.length(), RecordingCopyMode.DENOISE,
                    openOutput = { opened = true; destination },
                    checkActive = { if (++checks == limit) throw CancellationException() },
                    progress = { assertTrue(it < 100) })
            }
            assertEquals(limit, checks)
            assertEquals(limit > 64, opened)
            assertEquals(opened, closed)
            assertTrue(destination.size() < original.size)
            assertArrayEquals(original, file.readBytes())
        }
    }
}
