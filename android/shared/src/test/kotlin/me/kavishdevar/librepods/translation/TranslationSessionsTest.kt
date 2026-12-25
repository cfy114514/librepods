package me.kavishdevar.librepods.translation

import org.junit.Assert.*
import org.junit.Test

class TranslationSessionsTest {
    private val pair = TranslationPair("en-US", "zh-CN")
    @Test fun leavingBeforeCleanupClearsTheWholeTranscriptOnlyAtFinish() {
        for (leavingWhileStopping in listOf(true, false)) {
            val sessions = TranslationSessions()
            val lease = sessions.begin(pair, TranslationOutput.CAPTIONS)!!
            sessions.addLine(lease, TranslationLine(1, "private"), skipped = true)
            if (leavingWhileStopping) sessions.stop(lease)
            sessions.clearTranscript()
            assertEquals(1, sessions.state.value.lines.size)
            sessions.addLine(lease, TranslationLine(2, "more"))
            sessions.stop(lease, TranslationError.TIMEOUT)
            sessions.finish(lease)
            val state = sessions.state.value
            assertTrue(state.lines.isEmpty())
            assertEquals(0, state.skipped)
            assertEquals(TranslationError.TIMEOUT, state.error)
            val next = sessions.begin(pair, TranslationOutput.CAPTIONS)!!
            sessions.addLine(next, TranslationLine(1, "next"))
            sessions.finish(next)
            assertEquals("next", sessions.state.value.lines.single().original)
        }
    }

    @Test fun emptyAndSkippedResultsClearOnlyTheUnfinishedPreview() {
        val sessions = TranslationSessions()
        val lease = sessions.begin(pair, TranslationOutput.CAPTIONS)!!
        val first = TranslationLine(1, "complete")
        sessions.addLine(lease, first)
        for (skipped in listOf(false, true)) {
            sessions.partial(lease, "unfinished")
            sessions.addLine(lease, null, skipped)
            assertEquals("", sessions.state.value.partial)
            assertEquals(listOf(first), sessions.state.value.lines)
            assertEquals(if (skipped) 1 else 0, sessions.state.value.skipped)
        }
    }
    @Test fun closingSessionKeepsOwnershipUntilItsResourcesHaveFinished() {
        val sessions = TranslationSessions()
        val lease = sessions.begin(pair, TranslationOutput.AIRPODS)!!
        sessions.listening(lease)
        sessions.stop(lease, TranslationError.ROUTE_CHANGED)
        assertFalse(lease.active)
        assertNull(sessions.begin(pair, TranslationOutput.CAPTIONS))
        sessions.finish(lease)
        assertEquals(TranslationError.ROUTE_CHANGED, sessions.state.value.error)
        assertNotNull(sessions.begin(pair, TranslationOutput.CAPTIONS))
    }
    @Test fun lateModelAndSpeechCallbacksCannotChangeOrStopReplacementSession() {
        val sessions = TranslationSessions()
        val old = sessions.begin(pair, TranslationOutput.AIRPODS)!!
        sessions.stop(old)
        sessions.finish(old)
        val current = sessions.begin(pair, TranslationOutput.CAPTIONS)!!
        sessions.listening(current)
        sessions.addLine(current, TranslationLine(1, "hello"))
        sessions.listening(old)
        sessions.partial(old, "old speech")
        sessions.addLine(old, TranslationLine(2, "old"))
        sessions.translated(old, 1, "wrong result")
        sessions.stop(old, TranslationError.SERVICE)
        sessions.finish(old)
        assertEquals(TranslationPhase.LISTENING, sessions.state.value.phase)
        assertEquals(listOf(TranslationLine(1, "hello")), sessions.state.value.lines)
        assertTrue(current.active)
    }
    @Test fun explicitNullAndRepeatedStopsKeepTranslationStatusAndTranscriptSemantics() {
        val sessions = TranslationSessions()
        val lease = sessions.begin(pair, TranslationOutput.CAPTIONS)!!
        val line = TranslationLine(1, "hello", "你好")
        sessions.addLine(lease, line)
        sessions.partial(lease, "unfinished phrase")
        assertNull(sessions.stop(lease = null, error = TranslationError.PERMISSION))
        assertTrue(lease.active)
        assertEquals("unfinished phrase", sessions.state.value.partial)

        assertSame(lease, sessions.stop(error = TranslationError.TIMEOUT))
        assertSame(lease, sessions.find(lease.id))
        assertEquals("", sessions.state.value.partial)
        sessions.stop(lease, TranslationError.SERVICE)
        sessions.stop(lease)
        sessions.finish(lease)

        assertNull(sessions.find(lease.id))
        assertEquals(TranslationPhase.IDLE, sessions.state.value.phase)
        assertEquals(TranslationError.SERVICE, sessions.state.value.error)
        assertEquals(listOf(line), sessions.state.value.lines)
    }
    @Test fun transcriptMemoryAndPreviewRemainBoundedDuringLongSessions() {
        val sessions = TranslationSessions()
        val lease = sessions.begin(pair, TranslationOutput.CAPTIONS)!!
        repeat(10_000) { sessions.addLine(lease, TranslationLine(it.toLong(), "hello")) }
        assertEquals(12, sessions.state.value.lines.size)
        assertEquals(9988L, sessions.state.value.lines.first().id)
        sessions.partial(lease, "x".repeat(2000))
        assertEquals(1000, sessions.state.value.partial.length)
        sessions.translated(lease, 9999, "translation")
        assertEquals("translation", sessions.state.value.lines.last().translated)
        sessions.stop(lease)
        assertEquals("", sessions.state.value.partial)
    }
    @Test fun slowModelQueueDropsOldPendingWorkAndNeverTruncatesSentencesForTranslation() {
        val queue = TranslationSentenceQueue(2, 10)
        assertNull(queue.offer(" ").accepted)
        assertTrue(queue.offer("x".repeat(11)).skipped)
        assertNull(queue.take())
        val first = queue.offer(" one ").accepted!!
        val second = queue.offer("two").accepted!!
        val third = queue.offer("three")
        assertTrue(third.skipped)
        assertEquals(second, queue.take())
        assertEquals(third.accepted, queue.take())
        assertNull(queue.take())
        assertTrue(first.id < second.id)
        queue.offer("four")
        queue.clear()
        assertNull(queue.take())
    }
}
