package me.kavishdevar.librepods.services

import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import org.junit.Assert.*
import org.junit.Test

class HeadTrackingSessionTest {
    private val state = HeadTrackingSession()

    @Test fun stopThenStartCannotReuseAnOldDelayedResume() {
        val first = state.request(true, "AA")!!
        state.request(false, "AA")
        val second = state.request(true, "AA")!!
        assertNull(state.currentStart(first.id))
        assertEquals(second, state.currentStart(second.id))
        assertFalse(state.isCurrent(first))
    }

    @Test fun repeatedManualStartPreservesAnAlreadyRequestedStream() {
        val first = state.request(true, "AA")!!
        val second = state.request(true, "AA")!!
        assertEquals(first, second)
        assertTrue(state.isCurrent(first))
        assertTrue(state.isCurrent(second))
    }

    @Test fun repeatedStopsDoNotCreateNewStreamCommands() {
        val first = state.request(false, "AA")!!
        val last = (0 until 1000).map { state.request(false, "AA")!! }.last()
        assertEquals(first, last)
        assertTrue(state.isCurrent(first))
        assertTrue(state.isCurrent(last))
        assertNull(state.currentStart(last.id))
    }

    @Test fun anotherPeerCannotBorrowAnEarlierRequest() {
        val first = state.request(true, "AA")!!
        val second = state.request(true, "BB")!!
        assertEquals(first.id + 2, second.id)
        assertFalse(state.isCurrent(first))
        assertNull(state.currentStart(first.id))
        assertEquals("BB", state.currentStart(second.id)!!.peer)
    }

    @Test fun closeInvalidatesAllCommandsAndRejectsLateStart() {
        val first = state.request(true, "AA")!!
        state.close()
        assertFalse(state.isCurrent(first))
        assertFalse(state.capture().enabled)
        assertNull(state.currentStart(first.id))
        assertNull(state.request(true, "AA"))
    }

    @Test fun concurrentLeasesNeverShareAnIdAndOldReleasesCannotStopNewest() {
        val executor = Executors.newFixedThreadPool(4)
        val tickets = java.util.concurrent.ConcurrentLinkedQueue<HeadTrackingSession.Lease>()
        try {
            (0 until 4).map { worker -> executor.submit {
                repeat(1000) { tickets.add(state.acquire(HeadTrackingSession.Consumer.MANUAL, "AA")!!) }
            } }.forEach { it.get(5, TimeUnit.SECONDS) }
            assertEquals(4000, tickets.map { it.id }.toSet().size)
            val newest = tickets.maxBy { it.id }
            tickets.filter { it != newest }.forEach { assertNull(state.release(it)) }
            assertTrue(state.capture().enabled)
            assertFalse(state.release(newest)!!.enabled)
        } finally { executor.shutdownNow(); state.close() }
    }

    @Test fun previewExitCannotStopGestures() {
        val preview = state.acquire(HeadTrackingSession.Consumer.PREVIEW, "AA")!!
        val current = state.capture()
        val gesture = state.acquire(HeadTrackingSession.Consumer.GESTURE, "AA")!!
        assertEquals(current, state.release(preview))
        assertTrue(state.capture().enabled)
        assertFalse(state.release(gesture)!!.enabled)
    }

    @Test fun gestureCompletionCannotStopPreview() {
        val gesture = state.acquire(HeadTrackingSession.Consumer.GESTURE, "AA")!!
        val preview = state.acquire(HeadTrackingSession.Consumer.PREVIEW, "AA")!!
        assertTrue(state.release(gesture)!!.enabled)
        assertFalse(state.release(preview)!!.enabled)
    }

    @Test fun manualStopCannotReleaseAnotherConsumersLease() {
        state.acquire(HeadTrackingSession.Consumer.PREVIEW, "AA")
        state.request(true, "AA")
        assertTrue(state.request(false, "AA")!!.enabled)
    }

    @Test fun allThreeConsumersCanShareAnUnselectedPeerWithoutReplacingItsTicket() {
        val preview = state.acquire(HeadTrackingSession.Consumer.PREVIEW, null)!!
        val shared = state.capture()
        val gesture = state.acquire(HeadTrackingSession.Consumer.GESTURE, null)!!
        assertSame(shared, state.request(true, null))
        assertSame(shared, state.request(false, "AA"))
        assertSame(shared, state.release(gesture))
        assertSame(shared, state.release(preview))
        assertSame(shared, state.currentStart(shared.id))
        assertTrue(state.isCurrent(shared.copy()))

        val stopped = state.request(false, null)!!
        assertEquals(HeadTrackingSession.Ticket(shared.id + 1, false, null), stopped)
        assertNull(state.currentStart(shared.id))
        assertFalse(state.isCurrent(shared.copy()))
    }

    @Test fun releaseMatchesTheCurrentLeaseByItsFields() {
        val preview = state.acquire(HeadTrackingSession.Consumer.PREVIEW, "AA")!!
        val gesture = state.acquire(HeadTrackingSession.Consumer.GESTURE, "AA")!!
        val shared = state.capture()
        val equivalent = preview.copy(peer = charArrayOf('A', 'A').concatToString())
        assertEquals(preview, equivalent)
        assertNotSame(preview.peer, equivalent.peer)

        assertNull(state.release(preview.copy(consumer = HeadTrackingSession.Consumer.GESTURE)))
        assertNull(state.release(preview.copy(peer = "aa")))
        assertSame(shared, state.release(equivalent))
        assertNull(state.release(preview))
        assertFalse(state.release(gesture.copy())!!.enabled)
    }

    @Test fun latePreviewCloseCannotReleaseItsReplacement() {
        val first = state.acquire(HeadTrackingSession.Consumer.PREVIEW, "AA")!!
        val replacement = state.acquire(HeadTrackingSession.Consumer.PREVIEW, "AA")!!
        assertNull(state.release(first))
        assertTrue(state.capture().enabled)
        assertFalse(state.release(replacement)!!.enabled)
    }

    @Test fun joiningAndLeavingSharedStreamDoesNotResetItsCalibrationTicket() {
        state.acquire(HeadTrackingSession.Consumer.PREVIEW, "AA")
        val current = state.capture()
        val gesture = state.acquire(HeadTrackingSession.Consumer.GESTURE, "AA")!!
        assertEquals(current, state.capture())
        state.release(gesture)
        assertEquals(current, state.capture())
    }

    @Test fun selectingAnotherPeerInvalidatesEveryOldLease() {
        val old = HeadTrackingSession.Consumer.entries.map { state.acquire(it, "AA")!! }
        state.selectPeer("BB")
        assertFalse(state.capture().enabled)
        val fresh = state.acquire(HeadTrackingSession.Consumer.PREVIEW, "BB")!!
        old.forEach { assertNull(state.release(it)) }
        assertTrue(state.capture().enabled)
        assertFalse(state.release(fresh)!!.enabled)
    }

    @Test fun staleManualStopForAnotherPeerCannotCancelNewManualStart() {
        state.request(true, "BB")
        assertTrue(state.request(false, "AA")!!.enabled)
        assertFalse(state.request(false, "BB")!!.enabled)
    }

    @Test fun reselectingSamePeerPreservesExistingConsumers() {
        val lease = state.acquire(HeadTrackingSession.Consumer.GESTURE, "AA")!!
        val current = state.capture()
        state.selectPeer("AA")
        assertEquals(current, state.capture())
        assertFalse(state.release(lease)!!.enabled)
    }

    @Test fun closeDropsAllConsumersAndRejectsAcquisition() {
        val leases = HeadTrackingSession.Consumer.entries.map { state.acquire(it, "AA")!! }
        state.close()
        leases.forEach { assertNull(state.release(it)) }
        assertNull(state.acquire(HeadTrackingSession.Consumer.PREVIEW, "AA"))
        assertFalse(state.capture().enabled)
    }
}
