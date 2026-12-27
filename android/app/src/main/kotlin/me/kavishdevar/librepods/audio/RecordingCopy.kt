package me.kavishdevar.librepods.audio

import java.io.BufferedOutputStream
import java.io.DataInputStream
import java.io.File
import java.io.IOException
import java.io.OutputStream
import java.nio.channels.Channels
import java.nio.channels.FileChannel
import java.nio.file.LinkOption
import java.nio.file.StandardOpenOption
import kotlin.math.PI
import kotlin.math.roundToInt
import kotlin.math.sqrt
import kotlin.math.tan

internal enum class RecordingCopyMode { ORIGINAL, LOW_CUT, DENOISE }

private const val LOW_CUT_HZ = 85

/** Open a single read-only source. Only ask the document provider for an output
 * stream after validating the complete PCM layout and preparing the filters. */
internal fun writeRecordingCopy(
    source: File,
    expectedSize: Long,
    mode: RecordingCopyMode,
    openOutput: () -> OutputStream,
    checkActive: () -> Unit = {},
    progress: (Int) -> Unit = {}
) {
    checkActive()
    FileChannel.open(source.toPath(), StandardOpenOption.READ, LinkOption.NOFOLLOW_LINKS).use { channel ->
        if (channel.size() != expectedSize) throw IOException("Recording length changed")
        val input = DataInputStream(Channels.newInputStream(channel))
        val header = ByteArray(WAV_HEADER_BYTES)
        input.readFully(header)
        val format = recordingFormat(header, expectedSize) ?: throw IOException("Unsupported recording")
        val total = (expectedSize - WAV_HEADER_BYTES) / format.frameBytes
        val period = (format.rate + LOW_CUT_HZ - 1) / LOW_CUT_HZ
        val lowCut = if (mode != RecordingCopyMode.ORIGINAL && total >= period) {
            Array(format.channels) { LowCut(format.rate) }
        } else null
        val denoise = if (mode == RecordingCopyMode.DENOISE && RecordingNoiseFilter.supports(format, total)) {
            RecordingNoiseFilter(format).apply {
                analyze(total) { frame, buffer ->
                    checkActive()
                    channel.position(WAV_HEADER_BYTES + frame * format.frameBytes)
                    input.readFully(buffer)
                }
                channel.position(WAV_HEADER_BYTES.toLong())
            }
        } else null
        val block = denoise?.blockFrames ?: 8192
        val pcm = ByteArray(block * format.frameBytes)
        checkActive()
        // Own the destination directly. A buffered stream's close() would
        // retry a partially failed write or flush more data after cancellation.
        openOutput().use { destination ->
            val output = BufferedOutputStream(destination, 64 * 1024)
            output.write(header)
            var written = 0L
            var percent = 0
            fun emit(bytes: ByteArray, frames: Int) {
                checkActive()
                if (lowCut != null) {
                    if (written == 0L) {
                        for (lane in lowCut.indices) {
                            var sum = 0L
                            for (i in 0 until period) sum += bytes.sample(i * format.frameBytes + lane * 2)
                            lowCut[lane].seed(sum.toDouble() / period)
                        }
                    }
                    var offset = 0
                    repeat(frames) {
                        for (filter in lowCut) {
                            bytes.setSample(offset, filter.apply(bytes.sample(offset)))
                            offset += 2
                        }
                    }
                }
                output.write(bytes, 0, frames * format.frameBytes)
                written += frames
                val next = (written * 100 / total).toInt().coerceAtMost(99)
                if (next > percent) {
                    percent = next
                    progress(percent)
                }
            }
            val send = ::emit
            var remaining = total
            while (remaining > 0) {
                checkActive()
                val frames = minOf(block.toLong(), remaining).toInt()
                input.readFully(pcm, 0, frames * format.frameBytes)
                if (denoise == null) emit(pcm, frames) else denoise.push(pcm, frames, send)
                remaining -= frames
            }
            denoise?.push(pcm, 0, send)
            if (written != total || channel.size() != expectedSize) throw IOException("Incomplete recording")
            checkActive()
            output.flush()
        }
    }
    // The destination can fail or be cancelled while flushing or closing.
    checkActive()
    progress(100)
}

internal fun ByteArray.sample(offset: Int): Int =
    (this[offset].toInt() and 0xff) or (this[offset + 1].toInt() shl 8)

internal fun ByteArray.setSample(offset: Int, value: Double) {
    val pcm = value.roundToInt().coerceIn(-32768, 32767)
    this[offset] = pcm.toByte()
    this[offset + 1] = (pcm shr 8).toByte()
}

/** 85 Hz Butterworth high-pass, one two-pole section per channel. Seed the
 * delays from the first period's mean so a single peak doesn't set the baseline. */
private class LowCut(rate: Int) {
    private val k = tan(PI * LOW_CUT_HZ / rate)
    private val b0 = 1.0 / (1.0 + sqrt(2.0) * k + k * k)
    private val a1 = 2.0 * (k * k - 1.0) * b0
    private val a2 = (1.0 - sqrt(2.0) * k + k * k) * b0
    private var z1 = 0.0
    private var z2 = 0.0

    fun seed(mean: Double) {
        z1 = -mean * b0
        z2 = mean * b0
    }

    fun apply(sample: Int): Double {
        val scaled = sample * b0
        val y = scaled + z1
        z1 = z2 - 2.0 * scaled - a1 * y
        z2 = scaled - a2 * y
        return y
    }
}
