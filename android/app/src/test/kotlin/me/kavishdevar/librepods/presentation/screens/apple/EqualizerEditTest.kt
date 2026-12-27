package me.kavishdevar.librepods.presentation.screens.apple

import me.kavishdevar.librepods.core.bluetooth.aacp.types.CustomEq
import org.junit.Assert.*
import org.junit.Test

class EqualizerEditTest {
    private val initial = CustomEq(2, 14, 50, 82)
    private val writes = mutableListOf<CustomEq>()
    private val edit = editor(initial)

    private fun editor(eq: CustomEq) = EqualizerEdit(eq) { low, mid, high ->
        writes.add(CustomEq(2, low, mid, high))
    }

    @Test fun everyBandTransitionIsIdempotentAndKeepsUntouchedIncomingLevels() {
        for (band in EqBand.entries) for (start in 0..100) for (end in 0..100) {
            val base = band.set(initial, start)
            val other = EqBand.entries[(band.ordinal + 1) % 3]
            val reported = other.set(base, (start + end) % 101)
            val change = editor(base)
            writes.clear()
            assertEquals(start != end, change.change(band, end.toFloat()))
            change.report(reported)
            val expected = band.set(reported, end)
            assertEquals(expected, change.value)
            repeat(2) { change.flush() }
            change.report(expected)
            change.flush()
            assertEquals(if (start != end) listOf(expected) else emptyList(), writes)
            assertNull(change.submitted)
            assertNull(change.pending)
        }
    }

    @Test fun staleEchoWhileEditingADifferentBandDoesNotOverwriteTheLastGesture() {
        edit.change(EqBand.Low, 12f)
        edit.flush()
        edit.change(EqBand.Low, 29f)
        edit.flush()
        edit.change(EqBand.Mid, 91f)
        edit.report(initial.copy(low = 12, high = 74))
        assertEquals(CustomEq(2, 29, 91, 74), edit.value)
        edit.flush()
        edit.report(writes.last())
        assertEquals(listOf(12, 29, 29), writes.map { it.low })
        assertEquals(CustomEq(2, 29, 91, 74), writes.last())
        assertNull(edit.submitted)
    }

    @Test fun aTimedOutBandRollsBackWithoutLosingTheNextGesture() {
        edit.change(EqBand.Mid, 9f)
        edit.flush()
        edit.change(EqBand.High, 35f)
        edit.unconfirmed(initial)
        assertEquals(initial.copy(high = 35), edit.value)
        edit.flush()
        assertEquals(listOf(initial.copy(mid = 9), initial.copy(high = 35)), writes)
    }

    @Test fun restoringCanBeUndoneBeforeAndAfterAnEcho() {
        val saved = CustomEq(2, 75, 0, 100)
        assertFalse(edit.restore(initial))
        assertFalse(edit.restore(saved.copy(state = 1)))
        assertTrue(edit.restore(saved))
        assertTrue(edit.canUndo)
        edit.resetOrUndo()
        edit.flush()
        assertEquals(initial, edit.value)
        assertTrue(writes.isEmpty())

        edit.restore(saved)
        edit.flush()
        edit.report(saved)
        assertTrue(edit.canUndo)
        edit.resetOrUndo()
        edit.flush()
        assertEquals(listOf(saved, initial), writes)
        assertFalse(edit.canUndo)
    }

    @Test fun recallReplacesAllBandsButSwitchingOffDropsThePendingCurve() {
        val saved = initial.copy(low = 97)
        edit.restore(saved)
        edit.report(initial.copy(mid = 49, high = 99))
        assertEquals(saved, edit.value)
        edit.flush()
        assertEquals(listOf(saved), writes)
        edit.report(saved)
        edit.change(EqBand.Mid, 9f)
        assertFalse(edit.canUndo)
        edit.restore(initial)
        edit.report(initial.copy(state = 1))
        edit.flush()
        assertFalse(edit.canUndo)
        assertEquals(listOf(saved), writes)
    }

    @Test fun switchingOffCancelsWritesAndDiscardsUndo() {
        edit.resetOrUndo()
        assertTrue(edit.canUndo)
        edit.report(initial.copy(state = 1))
        assertFalse(edit.canUndo)
        assertFalse(edit.canReset)
        assertFalse(edit.change(EqBand.Low, 0f))
        edit.flush()
        assertTrue(writes.isEmpty())
    }

    @Test fun resetAndUndoWorkAcrossAnAcknowledgementButNeverResendAnUnchangedCurve() {
        val neutral = CustomEq(2, 50, 50, 50)
        edit.resetOrUndo()
        edit.flush()
        edit.report(neutral)
        assertTrue(edit.canUndo)
        edit.resetOrUndo()
        edit.flush()
        edit.report(initial)
        assertEquals(listOf(neutral, initial), writes)
        edit.report(neutral)
        edit.resetOrUndo()
        assertFalse(edit.canUndo)
        edit.flush()
        assertEquals(2, writes.size)
    }

    @Test fun nonFiniteAndOutOfRangeGesturesNeverSendInvalidValues() {
        for (value in listOf(Float.NaN, Float.NEGATIVE_INFINITY, Float.POSITIVE_INFINITY)) {
            assertFalse(edit.change(EqBand.Low, value))
        }
        assertTrue(edit.change(EqBand.Low, -7f))
        assertTrue(edit.change(EqBand.High, 102f))
        assertTrue(edit.change(EqBand.Mid, 27.9f))
        edit.flush()
        assertEquals(listOf(CustomEq(2, 0, 28, 100)), writes)
    }
}
