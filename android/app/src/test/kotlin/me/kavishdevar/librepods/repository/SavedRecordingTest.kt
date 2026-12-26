package me.kavishdevar.librepods.repository

import java.io.File
import java.nio.file.Files
import kotlin.uuid.Uuid
import kotlinx.coroutines.runBlocking
import me.kavishdevar.librepods.audio.WavWriter
import me.kavishdevar.librepods.audio.recordingDurationMs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class SavedRecordingTest {
    @get:Rule val temp = TemporaryFolder()

    @Test fun durationTracksTheWrittenPcmAcrossRatesAndChannels() {
        val file = temp.newFile("clip.wav")
        for (rate in listOf(8_000, 16_000, 44_100, 48_000, 96_000, 192_000)) {
            for (channels in 1..2) {
                WavWriter(file, rate, channels).use {
                    it.write(ByteArray(rate * channels * 3))
                }
                assertEquals(1_500L, recordingDurationMs(file, file.length()))
            }
        }
        val valid = file.readBytes()
        // Invalid rate, partial frame, forged payload lengths and legacy layouts remain openable.
        assertNull(recordingDurationMs(file, file.length() - 1))
        for (index in 0 until 44) {
            val corrupt = valid.copyOf()
            corrupt[index] = (corrupt[index].toInt() xor 1).toByte()
            file.writeBytes(corrupt)
            assertNull("Changed WAV header byte $index", recordingDurationMs(file, file.length()))
        }
        file.writeBytes(valid.copyOf(12))
        assertNull(recordingDurationMs(file, valid.size.toLong()))
    }

    @Test fun aListingCachesOnlyRequestedHeadersAndIgnoresLinksAndPartialFiles() = runBlocking {
        val repo = RecordingRepository(temp.root)
        val name = Uuid.random()
        fun clip(time: Int) = File(temp.root, "${name}_$time.wav").also { file ->
            WavWriter(file, 8_000, 1).use { it.write(ByteArray(32_000)) }
        }
        val older = clip(100)
        val newer = clip(500)
        Files.createSymbolicLink(File(temp.root, "${name}_600.wav").toPath(), older.toPath())
        newer.copyTo(File(temp.root, "${name}_700.part"))
        val list = repo.recordings()
        assertEquals(listOf(newer, older), list.map { it.file })
        assertEquals(32_044L, list.first().sizeBytes)
        assertEquals(2_000L, list.first().durationMs())
        newer.writeBytes(ByteArray(1))
        older.writeBytes(ByteArray(1))
        assertEquals(2_000L, list.first().durationMs())
        assertNull(list.last().durationMs())
        assertEquals(emptyList<SavedRecording>(), repo.recordings())
    }
}
