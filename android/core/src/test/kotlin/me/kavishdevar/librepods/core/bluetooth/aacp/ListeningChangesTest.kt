package me.kavishdevar.librepods.core.bluetooth.aacp

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ListeningChangesTest {
    @Test fun onlyTheRequestedModeFromThisConnectionClearsTheHint() = runTest {
        val changes = ListeningChanges { currentTime }
        assertNull(changes.request(1, 2))
        changes.open(1, this)
        for (invalid in listOf(-1, 0, 5, 255)) assertNull(changes.request(1, invalid))
        assertNull(changes.request(2, 2))
        val choice = checkNotNull(changes.request(1, 3))
        assertTrue(changes.canSend(choice))
        assertNull(changes.request(1, 3))
        changes.report(1, 2)
        changes.report(2, 3)
        assertEquals(ListeningChange(1, 3, true), changes.changes.value)
        changes.report(1, 3)
        assertNull(changes.changes.value)
        changes.unconfirmed(choice) // A matching physical change can arrive during flush.
        assertNull(changes.changes.value)
        assertFalse(changes.canSend(choice))
    }

    @Test fun replacingAQueuedRequestRetiresItsDeadlineAndLateFailure() = runTest {
        val changes = ListeningChanges { currentTime }
        changes.open(9, this)
        val old = checkNotNull(changes.request(9, 1))
        advanceTimeBy(3_500)
        repeat(1000) { changes.request(9, it % 2 + 1) }
        val last = checkNotNull(changes.request(9, 4))
        changes.report(9, 1)
        changes.unconfirmed(old)
        advanceTimeBy(500)
        runCurrent()
        assertFalse(changes.canSend(old))
        assertTrue(changes.canSend(last))
        assertEquals(ListeningChange(9, 4, true), changes.changes.value)
        advanceTimeBy(3_500)
        runCurrent()
        assertEquals(ListeningChange(9, 4, false), changes.changes.value)
        assertFalse(changes.canSend(last))
        advanceTimeBy(12_000)
        runCurrent()
        assertNull(changes.changes.value)
    }

    @Test fun aWakeupCannotSendAnOldSelectionBeforeTheScheduledDeadlineRuns() = runTest {
        var elapsed = 28L
        val changes = ListeningChanges { elapsed }
        changes.open(3, this)
        val old = checkNotNull(changes.request(3, 2))
        elapsed += 4_000
        assertFalse(changes.canSend(old))
        assertEquals(ListeningChange(3, 2, false), changes.changes.value)
        val retry = checkNotNull(changes.request(3, 2))
        changes.unconfirmed(old)
        assertTrue(changes.canSend(retry))
        changes.unconfirmed(retry)
        assertEquals(ListeningChange(3, 2, false), changes.changes.value)
        changes.report(3, 2)
        assertNull(changes.changes.value)
    }

    @Test fun aReplacementConnectionNeverInheritsARequest() = runTest {
        val changes = ListeningChanges { currentTime }
        changes.open(6, this)
        val old = checkNotNull(changes.request(6, 3))
        changes.open(7, this)
        assertNull(changes.changes.value)
        val next = checkNotNull(changes.request(7, 3))
        changes.report(6, 3)
        assertFalse(changes.canSend(old))
        assertTrue(changes.canSend(next))
        changes.close()
        assertFalse(changes.canSend(next))
        assertNull(changes.request(7, 4))
        assertNull(changes.changes.value)
    }
}
