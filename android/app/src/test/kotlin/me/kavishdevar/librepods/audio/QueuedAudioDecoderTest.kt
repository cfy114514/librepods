package me.kavishdevar.librepods.audio

import org.junit.Assert.*
import org.junit.Test

class QueuedAudioDecoderTest {
    private class Codec : QueuedAudioDecoder() {
        val accepted = mutableListOf<ByteArray>()
        val pending = ArrayDeque<Int>()
        val output = mutableListOf<Int>()
        var clockUs = 0L
        var endInputs = 0
        var blockInput = false
        var failUntil = 0L
        var neverEnds = false
        var prematureEnd = false
        var busyOutputs = 0
        var immediatePolls = 0
        var attempts = 0
        var outputError: Exception? = null

        override fun nowMillis() = clockUs / 1_000
        override fun close() = Unit

        override fun tryQueue(bytes: ByteArray, end: Boolean, timeoutUs: Long): Boolean {
            check(++attempts < 100_000) { "Unexpected busy loop" }
            if (blockInput || pending.isNotEmpty() || clockUs < failUntil) {
                clockUs += timeoutUs
                return false
            }
            if (end) {
                assertTrue(bytes.isEmpty())
                endInputs++
            } else {
                accepted += bytes
                pending += bytes.first().toInt() and 0xff
            }
            return true
        }

        override fun drain(timeoutUs: Long): Drain {
            if (timeoutUs == 0L) immediatePolls++
            if (prematureEnd) return Drain.END
            outputError?.let { throw it }
            if (busyOutputs > 0) {
                busyOutputs--
                clockUs += 1_000
                return Drain.MORE
            }
            if (pending.isNotEmpty()) {
                output += pending.removeFirst()
                return Drain.MORE
            }
            if (endInputs > 0 && !neverEnds) return Drain.END
            clockUs += timeoutUs
            return Drain.EMPTY
        }
    }

    @Test fun backpressureDrainsAnEntireReadyBurstBeforeRetryingTheSameFrame() {
        val codec = Codec()
        repeat(16) { codec.pending += it }
        val frame = byteArrayOf(16)
        codec.decode(frame)
        assertSame(frame, codec.accepted.single())
        assertEquals((0..16).toList(), codec.output)
        assertEquals(0L, codec.clockUs)
        assertEquals(2, codec.attempts)
    }

    @Test fun repeatedBurstsHaveNoMissingReorderedOrRepeatedFrames() {
        val codec = Codec()
        val expected = mutableListOf<Int>()
        repeat(4_096) { burst ->
            repeat(burst % 8) { offset ->
                val value = (burst + offset) and 0xff
                codec.pending += value
                expected += value
            }
            val next = (burst + 17) and 0xff
            codec.decode(byteArrayOf(next.toByte()))
            expected += next
        }
        codec.finish()
        assertEquals(expected, codec.output)
        assertEquals(4_096, codec.accepted.size)
        assertEquals(1, codec.endInputs)
    }

    @Test fun aFullCodecStillAcceptsOneEndMarkerAfterItsLastBurst() {
        val codec = Codec()
        repeat(128) { codec.pending += it }
        codec.finish()
        assertEquals((0..127).toList(), codec.output)
        assertEquals(1, codec.endInputs)
        assertTrue(codec.accepted.isEmpty())
        assertEquals(0L, codec.clockUs)
    }

    @Test fun noProgressFallsBackToTimedWaitsInsteadOfSpinning() {
        val codec = Codec()
        codec.failUntil = 30_000
        codec.decode(byteArrayOf(7))
        assertEquals(listOf(7), codec.output)
        assertEquals(30_000L, codec.clockUs)
        assertTrue(codec.attempts in 4..5)
    }

    @Test fun aStuckInputTimesOutWithoutQueueingTheFrameTwice() {
        val codec = Codec().apply { blockInput = true }
        val failure = assertThrows(IllegalStateException::class.java) { codec.decode(byteArrayOf(9)) }
        assertEquals("Audio decoder stopped accepting input", failure.message)
        assertTrue(codec.accepted.isEmpty())
        assertEquals(1_000_000L, codec.clockUs)
        assertTrue(codec.attempts in 100..101)
    }

    @Test fun outputStarvationAfterEndOfStreamIsBounded() {
        val codec = Codec().apply { neverEnds = true }
        val failure = assertThrows(IllegalStateException::class.java, codec::finish)
        assertEquals("Audio decoder did not finish", failure.message)
        assertEquals(1, codec.endInputs)
        assertEquals(1_000_000L, codec.clockUs)
    }

    @Test fun repeatedFormatOrBufferChangesCannotHangTheRecordingThread() {
        val codec = Codec().apply { busyOutputs = 10_000 }
        assertThrows(IllegalStateException::class.java) { codec.decode(byteArrayOf(7)) }
        assertTrue(codec.immediatePolls <= 1_001)
        assertEquals(1_000_000L, codec.clockUs)
    }

    @Test fun prematureEndStopsBothInputRetryAndOutputPolling() {
        for (blocked in listOf(false, true)) {
            val codec = Codec().apply { blockInput = blocked; prematureEnd = true }
            val err = assertThrows(IllegalStateException::class.java) { codec.decode(byteArrayOf(7)) }
            assertEquals("Audio decoder ended before the recording", err.message)
            assertEquals(1, codec.attempts)
        }
    }

    @Test fun invalidInputAndSinkFailuresAreNeverRetried() {
        val codec = Codec()
        assertThrows(IllegalArgumentException::class.java) { codec.decode(byteArrayOf()) }
        assertEquals(0, codec.attempts)
        val error = java.io.IOException("Storage full")
        codec.outputError = error
        val failure = assertThrows(java.io.IOException::class.java) { codec.decode(byteArrayOf(3)) }
        assertSame(error, failure)
        assertEquals(1, codec.accepted.size)
        assertEquals(1, codec.attempts)
    }
}
