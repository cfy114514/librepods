package me.kavishdevar.librepods.presentation.components.primitives

import org.junit.Assert.*
import org.junit.Test

class PreferenceEditTest {
    private val writes = mutableListOf<Int>()
    private val edit = PreferenceEdit(50, writes::add)

    @Test fun readingAndReturningToTheOriginalValueDoNotSave() {
        edit.refresh(50, writes::add)
        edit.flush()
        edit.change(45)
        edit.change(50)
        edit.flush()
        assertTrue(writes.isEmpty())
    }

    @Test fun anAcknowledgementPreservesANewerPendingDrag() {
        edit.change(63)
        edit.flush()
        edit.change(55)
        edit.refresh(63, writes::add)
        assertEquals(55, edit.value)
        edit.flush()
        edit.flush()
        assertEquals(listOf(63, 55), writes)
    }

    @Test fun externalResetWinsAndOldCallbacksAreNotRetained() {
        edit.change(72)
        val next = mutableListOf<Int>()
        edit.refresh(37, next::add)
        edit.flush()
        assertEquals(37, edit.value)
        edit.change(49)
        edit.flush()
        assertTrue(writes.isEmpty())
        assertEquals(listOf(49), next)
    }

    @Test fun rapidEditsCoalesceIntoOneCommitPerPause() {
        repeat(10_000) { edit.change(it) }
        edit.flush()
        edit.flush()
        edit.change(99)
        edit.change(9_999)
        edit.flush()
        assertEquals(listOf(9_999), writes)
    }
}
