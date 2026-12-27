package me.kavishdevar.librepods.core.bluetooth.aacp

import org.junit.Assert.*
import org.junit.Test

class ConversationLevelTest {
    private val frame = byteArrayOf(4, 0, 4, 0, 0x4b, 0, 2, 0, 1, 2)

    @Test fun everyLevelHasTheSameMeaningOnBothReportFlags() {
        for (value in 0..255) {
            for (flag in listOf(1, 129)) {
                frame[8] = flag.toByte()
                frame[9] = value.toByte()
                val level = requireNotNull(ConversationLevel.decode(frame))
                assertEquals(value, level)
                assertEquals(value in listOf(1, 2), ConversationLevel.speaking(level))
                assertEquals(value in listOf(0, 3, 6, 7, 8, 9), ConversationLevel.finished(level))
            }
        }
    }

    @Test fun neitherTruncatedOrExtendedFramesNorOtherSubtypesAreSpeech() {
        for (size in 0..1024) {
            if (size != frame.size) assertNull(ConversationLevel.decode(frame.copyOf(size)))
        }
        for (index in 0..8) for (value in 0..255) {
            if (value.toByte() == frame[index] || (index == 8 && value == 129)) continue
            val invalid = frame.copyOf().also { it[index] = value.toByte() }
            assertNull("index=$index value=$value", ConversationLevel.decode(invalid))
        }
    }
}
