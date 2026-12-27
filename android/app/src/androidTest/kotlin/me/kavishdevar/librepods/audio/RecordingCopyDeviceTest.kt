package me.kavishdevar.librepods.audio

import android.os.Environment
import android.os.ParcelFileDescriptor
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.random.Random
import org.junit.Assert.*
import org.junit.Test

/** Exercise Android's file channel implementation and non-seekable output
 * without a player, provider permission, user recording or microphone. */
class RecordingCopyDeviceTest {
    @Test fun aPrivateTakeCanBeExportedToANonSeekableAndroidPipe() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val folder = requireNotNull(context.getExternalFilesDir(Environment.DIRECTORY_RECORDINGS))
        val source = File.createTempFile("test-pcm-", ".part", folder)
        val reader = Executors.newSingleThreadExecutor()
        try {
            val rate = 64_000
            val frames = rate + 311
            WavWriter(source, rate, 2).use { it.write(Random(543).nextBytes(frames * 4)) }
            val original = source.readBytes()
            for (mode in RecordingCopyMode.entries) {
                val (read, write) = ParcelFileDescriptor.createPipe()
                val received = reader.submit<ByteArray> {
                    ParcelFileDescriptor.AutoCloseInputStream(read).use { it.readBytes() }
                }
                var percent = 0
                try {
                    writeRecordingCopy(
                        source, source.length(), mode,
                        openOutput = { ParcelFileDescriptor.AutoCloseOutputStream(write) },
                        progress = {
                            assertTrue(it > percent)
                            percent = it
                        }
                    )
                    assertEquals(100, percent)
                    val copy = received.get(15, TimeUnit.SECONDS)
                    assertEquals(original.size, copy.size)
                    assertArrayEquals(original.copyOf(WAV_HEADER_BYTES), copy.copyOf(WAV_HEADER_BYTES))
                    if (mode == RecordingCopyMode.ORIGINAL) assertArrayEquals(original, copy)
                    else assertFalse(original.contentEquals(copy))
                    assertArrayEquals(original, source.readBytes())
                } finally {
                    write.close()
                    read.close()
                }
            }
        } finally {
            reader.shutdownNow()
            source.delete()
        }
    }
}
