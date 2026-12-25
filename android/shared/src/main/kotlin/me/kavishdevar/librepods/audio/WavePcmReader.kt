package me.kavishdevar.librepods.audio

import java.io.Closeable
import java.io.DataInputStream
import java.io.InputStream

/** Bounded streaming reader for PCM WAV produced by Android TTS; output is signed PCM16. */
internal class WavePcmReader(input: InputStream, maxDataBytes: Long = 8L * 1024 * 1024) : Closeable {
    private val input = DataInputStream(input)
    val sampleRate: Int
    val channels: Int
    private val bits: Int
    private var remaining: Long
    /** Tiny prompts must be able to start even when the track is already routed before the first write. */
    val startThresholdFrames: Int
    private val bytes = ByteArray(4096)
    init {
        require(maxDataBytes > 0)
        val header = NativeWave.readHeader(this.input, bytes, maxDataBytes)
        sampleRate = (header ushr 16).toInt() and 0xffff
        channels = (header ushr 8).toInt() and 0xff
        bits = header.toInt() and 0xff
        remaining = header ushr 32
        startThresholdFrames = (remaining / (channels * (bits / 8))).coerceIn(1L, 256L).toInt()
    }
    fun read(destination: ShortArray): Int {
        if (remaining == 0L) return 0
        require(destination.size >= channels)
        val bytesPerSample = bits / 8
        val samples = minOf(destination.size, bytes.size / bytesPerSample).toLong()
            .coerceAtMost(remaining / bytesPerSample).toInt() / channels * channels
        input.readFully(bytes, 0, samples * bytesPerSample)
        NativeWave.decode(bytes, destination, samples, bits)
        remaining -= samples * bytesPerSample
        return samples
    }
    override fun close() = input.close()
}

private object NativeWave {
    init { System.loadLibrary("librepods_core") }

    external fun readHeader(input: DataInputStream, scratch: ByteArray, maxDataBytes: Long): Long
    external fun decode(bytes: ByteArray, output: ShortArray, samples: Int, bits: Int)
}
