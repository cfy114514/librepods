package me.kavishdevar.librepods.audio

/** The synchronous input and output sides of a recording decoder can block each other. */
internal abstract class QueuedAudioDecoder : AudioDecoder {
    protected enum class Drain { MORE, EMPTY, END }

    protected abstract fun nowMillis(): Long
    protected abstract fun tryQueue(bytes: ByteArray, end: Boolean, timeoutUs: Long): Boolean
    protected abstract fun drain(timeoutUs: Long): Drain

    final override fun decode(accessUnit: ByteArray) {
        require(accessUnit.isNotEmpty())
        submit(accessUnit, false)
        drainReady(nowMillis() + 1_000)
    }

    final override fun finish() {
        submit(byteArrayOf(), true)
        val deadline = nowMillis() + 1_000
        while (drain(10_000) != Drain.END) {
            check(nowMillis() < deadline) { "Audio decoder did not finish" }
        }
    }

    private fun submit(bytes: ByteArray, end: Boolean) {
        val deadline = nowMillis() + 1_000
        var timeoutUs = 0L
        while (!tryQueue(bytes, end, timeoutUs)) {
            // Releasing output can free input slots. Wait only when neither side moved.
            timeoutUs = if (drainReady(deadline)) 0L else 10_000L
            check(nowMillis() < deadline) { "Audio decoder stopped accepting input" }
        }
    }

    private fun drainReady(deadline: Long): Boolean {
        var progressed = false
        while (true) {
            when (drain(0)) {
                Drain.EMPTY -> return progressed
                Drain.END -> error("Audio decoder ended before the recording")
                Drain.MORE -> progressed = true
            }
            check(nowMillis() < deadline) { "Audio decoder did not finish draining" }
        }
    }
}
