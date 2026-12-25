package me.kavishdevar.librepods.audio

internal enum class LiveListenError {
    NO_HEADPHONES, NO_MICROPHONE, MICROPHONE_BUSY, PERMISSION, FOCUS_LOST,
    ROUTE_CHANGED, INITIALIZATION, READ_FAILED, WRITE_FAILED
}

internal class AudioRelayException(val reason: LiveListenError) : Exception(reason.name)

/** One reusable PCM buffer; partial writes cannot lose samples or create a backlog. */
internal class AudioRelay(
    private val read: (ShortArray) -> Int,
    private val write: (ShortArray, Int, Int) -> Int,
    private val active: () -> Boolean,
    private val routeSafe: () -> Boolean,
    private val gain: () -> Float,
    private val idle: () -> Unit,
    private val nowMillis: () -> Long = { System.nanoTime() / 1_000_000 },
    private val chunkSamples: Int = 480,
    private val stallMillis: Long = 1500
) {
    init { require(chunkSamples > 0 && stallMillis > 0) }

    fun run() {
        val pcm = ShortArray(chunkSamples)
        var readStartedAt = nowMillis()
        while (active()) {
            if (!routeSafe()) throw AudioRelayException(LiveListenError.ROUTE_CHANGED)
            val count = read(pcm)
            if (!active()) return
            if (count < 0 || count > pcm.size) throw AudioRelayException(LiveListenError.READ_FAILED)
            if (count == 0) {
                if (nowMillis() - readStartedAt >= stallMillis) throw AudioRelayException(LiveListenError.READ_FAILED)
                idle()
                continue
            }
            val amplification = gain().takeIf { it.isFinite() }?.coerceIn(0f, 2f) ?: 1f
            if (amplification != 1f) NativePcmGain.apply(pcm, count, amplification)
            var offset = 0
            var lastWriteAt = nowMillis()
            while (offset < count && active()) {
                if (!routeSafe()) throw AudioRelayException(LiveListenError.ROUTE_CHANGED)
                val written = write(pcm, offset, count - offset)
                if (written < 0 || written > count - offset) throw AudioRelayException(LiveListenError.WRITE_FAILED)
                if (written == 0) {
                    if (nowMillis() - lastWriteAt >= stallMillis) throw AudioRelayException(LiveListenError.WRITE_FAILED)
                    idle()
                } else {
                    offset += written
                    lastWriteAt = nowMillis()
                }
            }
            // Time waiting for the output buffer is not a microphone stall.
            readStartedAt = lastWriteAt
        }
    }
}

private object NativePcmGain {
    init { System.loadLibrary("librepods_core") }

    external fun apply(pcm: ShortArray, samples: Int, gain: Float)
}
