package me.kavishdevar.librepods.services

import me.kavishdevar.librepods.bluetooth.ConversationAwarenessReading
import me.kavishdevar.librepods.bluetooth.NativeAacp
import me.kavishdevar.librepods.services.ConversationAwarenessState.Change.*
import org.junit.Assert.*
import org.junit.Test

class ConversationAwarenessStateTest {
    private fun ConversationAwarenessState.updateFromPacket(level: Int): ConversationAwarenessState.Change {
        val frame = byteArrayOf(4, 0, 4, 0, 0x4b, 0, 2, 0, 0, level.toByte())
        val reading = ConversationAwarenessReading((NativeAacp.inspectFrame(frame) ushr 8).toInt())
        return reading.desiredSpeaking?.let(::applyDesired) ?: NONE
    }

    @Test fun documentedEndLevelThreeRestoresWithoutANoiseModeSwitch() {
        val state = ConversationAwarenessState()
        assertEquals(LOWER, state.updateFromPacket(1))
        assertEquals(NONE, state.updateFromPacket(2))
        assertEquals(RESTORE, state.updateFromPacket(3))
        assertFalse(state.isSpeaking)
        assertEquals(NONE, state.updateFromPacket(8))
        assertEquals(NONE, state.updateFromPacket(9))
    }

    @Test fun allExistingFirmwareEndLevelsStillRestore() {
        for (end in listOf(3, 6, 8, 9)) {
            val state = ConversationAwarenessState()
            assertEquals(LOWER, state.updateFromPacket(2))
            assertEquals(RESTORE, state.updateFromPacket(end))
            assertEquals(NONE, state.updateFromPacket(end))
        }
    }

    @Test fun anIntermediateReplacingAQueuedStartStillLowersVolume() {
        val incoming = ConversationAwarenessState()
        val output = ConversationAwarenessState()
        incoming.updateFromPacket(1)
        incoming.updateFromPacket(4)
        incoming.updateFromPacket(5)
        assertTrue(incoming.isSpeaking)
        assertEquals(LOWER, output.applyDesired(incoming.isSpeaking))
        incoming.updateFromPacket(3)
        assertEquals(RESTORE, output.applyDesired(incoming.isSpeaking))
    }

    @Test fun aWholeConversationEndingBeforeTheMainQueueRunsNeedsNoVolumeMutation() {
        val incoming = ConversationAwarenessState()
        val output = ConversationAwarenessState()
        incoming.updateFromPacket(1)
        incoming.updateFromPacket(3)
        assertEquals(NONE, output.applyDesired(incoming.isSpeaking))
    }

    @Test fun newConnectionAndUnknownLevelsCannotInventSpeechOrReplayTheOldSession() {
        val state = ConversationAwarenessState()
        state.updateFromPacket(1)
        state.reset()
        for (level in listOf(0, 4, 5, 7, 10, 127, 255)) assertEquals(NONE, state.updateFromPacket(level))
        assertFalse(state.isSpeaking)
        assertEquals(NONE, state.updateFromPacket(3))
        assertEquals(LOWER, state.updateFromPacket(2))
        assertEquals(NONE, state.updateFromPacket(127))
        assertTrue(state.isSpeaking)
    }
}
