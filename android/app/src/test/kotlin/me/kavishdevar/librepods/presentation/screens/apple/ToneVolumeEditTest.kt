package me.kavishdevar.librepods.presentation.screens.apple

import org.junit.Assert.*
import org.junit.Test

class ToneVolumeEditTest {
    private val writes = mutableListOf<ByteArray>()
    private fun editor(initial: Int?) = AccessoryLevelEdit.tone(initial) { writes.add(it) }

    @Test fun openingWithFallbackThenReceivingReportsIsReadOnly() {
        val tone = editor(null)
        assertEquals(75f, tone.value, 0f)
        tone.flush()
        for (level in listOf(40, 15, 100)) {
            tone.report(level)
            assertEquals(level.toFloat(), tone.value, 0f)
            tone.flush()
        }
        assertTrue(writes.isEmpty())
    }

    @Test fun exitingBeforeDebounceFlushesOnlyTheFinalGestureOnce() {
        val tone = editor(75)
        tone.change(44f)
        tone.change(15f)
        tone.flush()
        tone.flush()
        assertArrayEquals(byteArrayOf(15, 0x50), writes.single())
    }

    @Test fun lateAccessoryEchoCannotReplaceANewerGesture() {
        val tone = editor(75)
        tone.change(40f)
        tone.flush()
        tone.change(17f)
        tone.report(40)
        assertEquals(17f, tone.value, 0f)
        tone.flush()
        assertEquals(listOf(40, 17), writes.map { it.first().toInt() })
        tone.report(20)
        assertEquals(20f, tone.value, 0f)
    }

    @Test fun cancelledOrAlreadyAcknowledgedChangesDoNotWrite() {
        val tone = editor(45)
        tone.change(85f)
        tone.change(45f)
        tone.flush()
        tone.change(83f)
        tone.report(83)
        tone.flush()
        assertTrue(writes.isEmpty())
    }

    @Test fun rejectsNonFiniteValuesAndBoundsTheWireLevel() {
        val tone = editor(75)
        tone.change(Float.NaN)
        tone.change(Float.NEGATIVE_INFINITY)
        tone.flush()
        tone.change(-1f)
        tone.flush()
        tone.change(120f)
        tone.flush()
        assertEquals(listOf(15, 100), writes.map { it.first().toInt() })
    }

    @Test fun aLowReportIsDisplayedAtTheMinimumWithoutOverwritingIt() {
        for (level in 0..15) {
            val tone = editor(level)
            assertEquals(15f, tone.value, 0f)
            tone.report(0)
            assertEquals(15f, tone.value, 0f)
            tone.flush()
        }
        assertTrue(writes.isEmpty())
    }
}
