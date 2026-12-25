package me.kavishdevar.librepods.audio

import me.kavishdevar.librepods.translation.TranslationError
import me.kavishdevar.librepods.translation.TranslationLine
import me.kavishdevar.librepods.translation.TranslationOutput
import me.kavishdevar.librepods.translation.TranslationPair
import me.kavishdevar.librepods.translation.TranslationSessions
import org.junit.Assert.*
import org.junit.Test

class CaptureRouteTest {
    private val pair = TranslationPair("en", "zh")
    private val headset = "01:23:45:67:89:AB"

    @Test fun playbackRouteLossIsNotReportedAsATranslationFailure() {
        assertEquals(TranslationError.ROUTE_CHANGED, LiveListenError.ROUTE_CHANGED.translationError())
        assertEquals(TranslationError.AUDIO, LiveListenError.WRITE_FAILED.translationError())
    }

    @Test fun aPendingOrStoppingRelayCannotBeRetargeted() {
        val sessions = LiveListenSessions()
        val lease = sessions.begin(headset)!!
        assertNull(sessions.begin("another"))
        assertEquals(headset, lease.address)
        sessions.listening(lease)
        assertEquals(headset, sessions.state.value.address)
        sessions.stop(lease)
        assertNull(sessions.begin("another"))
        sessions.finish(lease)
        assertNull(sessions.state.value.address)
        val next = sessions.begin("another")!!
        sessions.finish(lease)
        assertEquals(next.address, sessions.state.value.address)
    }

    @Test fun translationsReleaseTheAddressAndCanClearTheTranscriptOnlyWhenIdle() {
        val sessions = TranslationSessions()
        for (mode in TranslationOutput.entries) {
            val session = sessions.begin(pair, mode, headset)!!
            val expected = headset.takeIf { mode == TranslationOutput.AIRPODS }
            assertEquals(expected, session.address)
            assertEquals(expected, sessions.state.value.address)
            sessions.addLine(session, TranslationLine(1, "Hello"))
            sessions.clearTranscript()
            assertEquals(1, sessions.state.value.lines.size)
            sessions.stop(session)
            sessions.finish(session)
            assertNull(sessions.state.value.address)
            sessions.clearTranscript()
            sessions.translated(session, 1, "你好")
            assertTrue(sessions.state.value.lines.isEmpty())
        }
    }
}
