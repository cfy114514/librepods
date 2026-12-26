package me.kavishdevar.librepods.audio

import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Single-owner, little-endian 16-bit PCM. Lengths are derived from successfully written frames. */
internal class WavWriter(file: File, val sampleRate: Int, val channels: Int) : AutoCloseable {
    private val alignment = channels * 2
    private val bytesPerSecond = sampleRate * alignment
    private val output: RandomAccessFile
    private var closed = false
    private var bytes = 0L
    val durationMs: Long get() = bytes * 1000L / bytesPerSecond

    init {
        require(sampleRate in 8_000..192_000 && channels in 1..2)
        output = RandomAccessFile(file, "rw")
        try {
            output.setLength(0)
            output.write(header())
        } catch (error: Exception) {
            output.close()
            throw error
        }
    }

    fun write(pcm: ByteArray) {
        check(!closed)
        require(pcm.size % alignment == 0) { "Incomplete PCM frame" }
        if (bytes + pcm.size > 0xffff_ffffL - 36) throw IOException("RIFF size limit reached")
        output.write(pcm)
        bytes += pcm.size
    }

    override fun close() {
        if (closed) return
        closed = true
        output.use {
            it.setLength(WAV_HEADER_BYTES + bytes)
            it.seek(0)
            it.write(header())
            it.fd.sync()
        }
    }

    private fun header() = pcmHeader(sampleRate, channels, bytes)
}

internal const val WAV_HEADER_BYTES = 44

/** Only report a duration for the PCM layout this recorder writes. A legacy or
 * partial file can still be opened in a player without a misleading duration. */
internal fun recordingDurationMs(file: File, fileBytes: Long): Long? {
    val bytes = fileBytes - WAV_HEADER_BYTES
    if (bytes !in 1..(0xffff_ffffL - 36)) return null
    val header = ByteArray(WAV_HEADER_BYTES)
    try {
        file.inputStream().use { java.io.DataInputStream(it).readFully(header) }
    } catch (_: IOException) {
        return null
    } catch (_: SecurityException) {
        return null
    }
    val data = ByteBuffer.wrap(header).order(ByteOrder.LITTLE_ENDIAN)
    val rate = data.getInt(24)
    val channels = data.getShort(22).toInt()
    if (rate !in 8_000..192_000 || channels !in 1..2 || bytes % (channels * 2) != 0L) return null
    if (!header.contentEquals(pcmHeader(rate, channels, bytes))) return null
    return bytes * 1000L / (rate * channels * 2)
}

private fun pcmHeader(sampleRate: Int, channels: Int, bytes: Long) =
    ByteBuffer.allocate(WAV_HEADER_BYTES).order(ByteOrder.LITTLE_ENDIAN).apply {
        val alignment = channels * 2
        put("RIFF".toByteArray())
        putInt((36 + bytes).toInt())
        put("WAVEfmt ".toByteArray())
        putInt(16)
        putShort(1)
        putShort(channels.toShort())
        putInt(sampleRate)
        putInt(sampleRate * alignment)
        putShort(alignment.toShort())
        putShort(16)
        put("data".toByteArray())
        putInt(bytes.toInt())
    }.array()
