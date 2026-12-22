package me.kavishdevar.librepods.translation

import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.CyclicBarrier
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import me.kavishdevar.librepods.bluetooth.runConcurrentWorkers
import org.junit.Assert.*
import org.junit.Test

class RecognitionTurnsTest {
    @Test fun spokenOutputInvalidatesOldRecognitionAndBlocksNewListening() {
        val turns = RecognitionTurns()
        val original = turns.begin()!!
        turns.pause()
        assertFalse(turns.complete(original))
        assertNull(turns.begin())
        turns.resume()
        val next = turns.begin()!!
        assertFalse(turns.accepts(original))
        assertFalse(turns.complete(original))
        assertTrue(turns.accepts(next))
    }
    @Test fun duplicateResultsAndErrorCannotCompleteAnotherTurn() {
        val turns = RecognitionTurns()
        val first = turns.begin()!!
        assertNull(turns.begin())
        assertTrue(turns.complete(first))
        val second = turns.begin()!!
        assertFalse(turns.complete(first))
        assertTrue(turns.complete(second))
        assertFalse(turns.complete(second))
    }
    @Test fun watchdogFromCancelledListeningCannotStopReplacement() {
        val turns = RecognitionTurns()
        val first = turns.begin()!!
        turns.pause()
        turns.resume()
        val replacement = turns.begin()!!
        assertFalse(turns.accepts(first))
        assertTrue(turns.accepts(replacement))
    }

    @Test fun blockedAndRepeatedCommandsLeaveTheActiveTurnAndIdCounterUnchanged() {
        val turns = RecognitionTurns()
        turns.pause()
        turns.pause()
        assertNull(turns.begin())
        assertFalse(turns.complete(0))
        turns.resume()
        turns.resume()
        val first = turns.begin()!!
        assertEquals(1L, first)

        turns.resume()
        assertTrue(turns.accepts(first))
        assertFalse(turns.complete(Long.MAX_VALUE))
        assertFalse(turns.accepts(Long.MIN_VALUE))
        assertNull(turns.begin())
        turns.pause()
        assertFalse(turns.complete(first))
        assertNull(turns.begin())
        turns.resume()

        val replacement = turns.begin()!!
        assertEquals(first + 1, replacement)
        assertFalse(turns.complete(first))
        assertTrue(turns.complete(replacement))
        assertEquals(replacement + 1, turns.begin())
    }

    @Test fun concurrentStartsAndCompletionsEachHaveExactlyOneWinner() {
        val turns = RecognitionTurns()
        val workers = 8
        val barrier = CyclicBarrier(workers)
        val admitted = ConcurrentLinkedQueue<Long>()
        runConcurrentWorkers(workers, task = {
            barrier.await(5, TimeUnit.SECONDS)
            turns.begin()?.let(admitted::add)
        })
        assertEquals(listOf(1L), admitted.toList())
        val finished = AtomicInteger()
        runConcurrentWorkers(workers, task = {
            barrier.await(5, TimeUnit.SECONDS)
            if (turns.complete(admitted.single())) finished.incrementAndGet()
        })
        assertEquals(1, finished.get())
        assertEquals(2L, turns.begin())
    }
}

class RecognitionFailurePolicyTest {
    @Test fun silenceRetriesAfterOneSecondEvenWithConsecutiveBusyErrors() {
        for (busyCount in 0..2) {
            val decision = planRecognitionFailure(RecognitionFailureKind.SILENCE, busyCount)
            assertEquals(1_000L, decision.retryMillis)
            assertNull(decision.stopError)
        }
    }

    @Test fun busyUsesTheAlreadyIncrementedCountAndStopsAfterTwoRetries() {
        for ((busyCount, delay) in listOf(1 to 1_500L, 2 to 3_000L)) {
            val decision = planRecognitionFailure(RecognitionFailureKind.BUSY, busyCount)
            assertEquals(delay, decision.retryMillis)
            assertNull(decision.stopError)
        }
        for (busyCount in listOf(3, 4, Int.MAX_VALUE)) {
            val decision = planRecognitionFailure(RecognitionFailureKind.BUSY, busyCount)
            assertNull(decision.retryMillis)
            assertEquals(TranslationError.SERVICE, decision.stopError)
        }
    }

    @Test fun terminalErrorsPreserveTheirReasonWithoutSchedulingAnotherListen() {
        val terminal = mapOf(
            RecognitionFailureKind.LANGUAGE_MODEL to TranslationError.LANGUAGE_MODEL,
            RecognitionFailureKind.PERMISSION to TranslationError.PERMISSION,
            RecognitionFailureKind.AUDIO to TranslationError.AUDIO,
            RecognitionFailureKind.SERVICE to TranslationError.SERVICE,
        )
        for ((kind, error) in terminal) {
            val decision = planRecognitionFailure(kind, busyCount = 2)
            assertNull(decision.retryMillis)
            assertEquals(error, decision.stopError)
        }
    }
}
