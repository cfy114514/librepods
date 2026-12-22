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
            it.setLength(44L + bytes)
            it.seek(0)
            it.write(header())
            it.fd.sync()
        }
    }

    private fun header(): ByteArray = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN).apply {
        put("RIFF".toByteArray())
        putInt((36 + bytes).toInt())
        put("WAVEfmt ".toByteArray())
        putInt(16)
        putShort(1)
        putShort(channels.toShort())
        putInt(sampleRate)
        putInt(bytesPerSecond)
        putShort(alignment.toShort())
        putShort(16)
        put("data".toByteArray())
        putInt(bytes.toInt())
    }.array()
}
