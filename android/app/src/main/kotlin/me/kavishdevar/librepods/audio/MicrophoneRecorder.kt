package me.kavishdevar.librepods.audio

import java.io.File
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.ReceiveChannel
import kotlinx.coroutines.withTimeoutOrNull
import me.kavishdevar.librepods.core.data.audio.MicrophoneFrame
import me.kavishdevar.librepods.core.data.audio.MicrophoneState
import me.kavishdevar.librepods.core.data.recording.RecordingError
import me.kavishdevar.librepods.utils.calculateLevel

/** Runs on a single IO coroutine for one recording. The final file appears only after close. */
internal class MicrophoneRecorder(
    private val timeoutMillis: Long = 5_000L,
    private val decoder: (PcmSink) -> AudioDecoder = ::EldDecoder,
) {
    suspend fun record(
        frames: ReceiveChannel<MicrophoneFrame>,
        file: File,
        publish: (MicrophoneState) -> Unit,
    ): RecordingError? {
        var writer: WavWriter? = null
        var staging: File? = null
        var lastPublished = -1L
        var received = 0L
        var error: RecordingError? = null

        fun save(pcm: ByteArray, rate: Int, channels: Int) {
            if (pcm.isEmpty()) return
            val target = writer ?: run {
                val dir = file.parentFile ?: throw IOException("Missing recording directory")
                if (!dir.isDirectory && !dir.mkdirs() && !dir.isDirectory) throw IOException("Storage unavailable")
                val temp = File.createTempFile("recording-", ".part", dir)
                staging = temp
                WavWriter(temp, rate, channels).also { writer = it }
            }
            check(rate == target.sampleRate && channels == target.channels)
            target.write(pcm)
            if (lastPublished < 0 || target.durationMs - lastPublished >= 50) {
                lastPublished = target.durationMs
                publish(MicrophoneState(
                    isActive = true, packetsReceived = received, durationMs = target.durationMs,
                    level = calculateLevel(pcm)
                ))
            }
        }

        try {
            var next = withTimeoutOrNull(timeoutMillis) { frames.receiveCatching() }?.getOrNull()
                ?: return RecordingError.NO_AUDIO
            decoder(::save).use { codec ->
                while (true) {
                    received++
                    codec.decode(next.accessUnit)
                    val result = withTimeoutOrNull(timeoutMillis) { frames.receiveCatching() }
                    if (result == null) {
                        error = RecordingError.NO_AUDIO
                        break
                    }
                    next = result.getOrNull() ?: break
                }
                codec.finish()
            }
            if (writer == null) error = RecordingError.NO_AUDIO
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: IOException) {
            error = RecordingError.STORAGE
        } catch (_: SecurityException) {
            error = RecordingError.STORAGE
        } catch (_: Exception) {
            error = RecordingError.DECODE
        } finally {
            val temp = staging
            try {
                // Preserve already decoded, complete samples even when the service is cancelled.
                writer?.close()
                if (temp != null && writer != null && temp.length() > 44L &&
                    (file.exists() || !temp.renameTo(file))) error = RecordingError.STORAGE
            } catch (_: Exception) {
                error = RecordingError.STORAGE
            } finally {
                if (temp != null) runCatching { temp.delete() }
            }
        }
        return error
    }
}
