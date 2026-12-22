package me.kavishdevar.librepods.audio

import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.os.SystemClock
import java.nio.ByteBuffer

internal typealias PcmSink = (pcm: ByteArray, sampleRate: Int, channels: Int) -> Unit

internal interface AudioDecoder : AutoCloseable {
    fun decode(accessUnit: ByteArray)
    fun finish()
}

/** One codec per recording, created only after the first frame arrives. */
internal class EldDecoder(private val onPcm: PcmSink) : AudioDecoder {
    private val info = MediaCodec.BufferInfo()
    private val codec = MediaCodec.createDecoderByType(MediaFormat.MIMETYPE_AUDIO_AAC)
    private var rate = 64_000
    private var channels = 1

    init {
        try {
            val format = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, rate, channels)
            format.setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectELD)
            format.setByteBuffer("csd-0", ByteBuffer.wrap(byteArrayOf(0xF8.toByte(), 0xE6.toByte(), 0x30, 0)))
            codec.configure(format, null, null, 0)
            codec.start()
        } catch (error: Exception) {
            codec.release()
            throw error
        }
    }

    override fun decode(accessUnit: ByteArray) {
        require(accessUnit.isNotEmpty())
        submit(accessUnit, 0)
        while (drain(0) == Drain.MORE) {
            // Drain all immediately available buffers before queuing another access unit.
        }
    }

    override fun finish() {
        submit(byteArrayOf(), MediaCodec.BUFFER_FLAG_END_OF_STREAM)
        val deadline = SystemClock.elapsedRealtime() + 1_000
        while (drain(10_000) != Drain.END) {
            check(SystemClock.elapsedRealtime() < deadline) { "Audio decoder did not finish" }
        }
    }

    private fun submit(bytes: ByteArray, flags: Int) {
        val deadline = SystemClock.elapsedRealtime() + 1_000
        while (true) {
            val index = codec.dequeueInputBuffer(10_000)
            if (index >= 0) {
                checkNotNull(codec.getInputBuffer(index)).apply {
                    clear()
                    put(bytes)
                }
                codec.queueInputBuffer(index, 0, bytes.size, 0, flags)
                return
            }
            // Some codecs stall input until already decoded output is consumed.
            drain(0)
            check(SystemClock.elapsedRealtime() < deadline) { "Audio decoder stopped accepting input" }
        }
    }

    private enum class Drain { MORE, EMPTY, END }

    private fun drain(timeoutUs: Long): Drain {
        val index = codec.dequeueOutputBuffer(info, timeoutUs)
        if (index == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
            val format = codec.outputFormat
            rate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            channels = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
            check(format.getInteger(MediaFormat.KEY_PCM_ENCODING, AudioFormat.ENCODING_PCM_16BIT) ==
                AudioFormat.ENCODING_PCM_16BIT)
            return Drain.MORE
        }
        if (index < 0) return Drain.EMPTY
        try {
            if (info.size > 0 && info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0) {
                val buffer = checkNotNull(codec.getOutputBuffer(index))
                buffer.position(info.offset)
                buffer.limit(info.offset + info.size)
                val pcm = ByteArray(info.size)
                buffer.get(pcm)
                onPcm(pcm, rate, channels)
            }
        } finally {
            codec.releaseOutputBuffer(index, false)
        }
        return if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) Drain.END else Drain.MORE
    }

    override fun close() {
        try {
            codec.stop()
        } finally {
            codec.release()
        }
    }
}
