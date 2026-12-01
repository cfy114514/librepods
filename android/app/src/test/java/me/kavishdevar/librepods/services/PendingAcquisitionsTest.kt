package me.kavishdevar.librepods.services

import org.junit.Assert.*
import org.junit.Test

class PendingAcquisitionsTest {
    private val acquisitions = PendingAcquisitions<Int, String>(setOf(1, 2))

    @Test fun serviceReplacementReusesUndeliveredRegistration() {
        val first = acquisitions.offer(1, "old") { true }!!
        assertTrue(first.acquire)
        assertTrue(acquisitions.start(first.ticket) { true }.ready)
        repeat(10_000) {
            val next = acquisitions.offer(1, "new-$it") { true }!!
            assertFalse(next.acquire)
            assertEquals(first.ticket, next.ticket)
        }
        assertEquals("new-9999", acquisitions.take(first.ticket))
        assertNull(acquisitions.finished(first.ticket))
    }

    @Test fun stoppedCallerCannotReplaceAValidSuccessor() {
        val first = acquisitions.offer(1, "live") { true }!!
        assertNull(acquisitions.offer(1, "stopped") { false })
        assertEquals("live", acquisitions.take(first.ticket))
    }

    @Test fun nextAcquisitionWaitsForThePreviousResourceToClose() {
        val first = acquisitions.offer(1, "old") { true }!!
        assertEquals("old", acquisitions.take(first.ticket))
        repeat(500) { assertFalse(acquisitions.offer(1, "pending-$it") { true }!!.acquire) }
        assertNull(acquisitions.take(first.ticket))
        assertNull(acquisitions.rejected(first.ticket))
        val next = acquisitions.finished(first.ticket)!!
        assertTrue(next.acquire)
        assertNotEquals(first.ticket, next.ticket)
        assertEquals("pending-499", acquisitions.take(next.ticket))
    }

    @Test fun rejectionTargetsTheLatestWaitingOwnerAndAllowsANewRequest() {
        val old = acquisitions.offer(1, "old") { true }!!
        val replacement = acquisitions.offer(1, "replacement") { true }!!
        assertEquals("old", replacement.previous)
        assertEquals("replacement", acquisitions.rejected(old.ticket))
        val next = acquisitions.offer(1, "retry") { true }!!
        assertNotEquals(old.ticket, next.ticket)
        assertNull(acquisitions.rejected(old.ticket))
        assertEquals("retry", acquisitions.take(next.ticket))
    }

    @Test fun anInvalidOwnerIsRetiredBeforePlatformRegistration() {
        val old = acquisitions.offer(1, "invalid") { true }!!
        val start = acquisitions.start(old.ticket) { false }
        assertFalse(start.ready)
        assertEquals("invalid", start.rejected)
        assertNull(acquisitions.take(old.ticket))
        assertTrue(acquisitions.offer(1, "valid") { true }!!.acquire)
    }

    @Test fun duplicateStartAndCompletionCannotAffectAnotherGeneration() {
        val old = acquisitions.offer(1, "old") { true }!!
        assertTrue(acquisitions.start(old.ticket) { true }.ready)
        assertFalse(acquisitions.start(old.ticket) { true }.ready)
        assertEquals("old", acquisitions.take(old.ticket))
        acquisitions.offer(1, "new") { true }
        val next = acquisitions.finished(old.ticket)!!
        assertNull(acquisitions.finished(old.ticket))
        assertNull(acquisitions.rejected(old.ticket))
        assertEquals("new", acquisitions.take(next.ticket))
    }

    @Test fun independentProfilesDoNotBlockEachOther() {
        val a = acquisitions.offer(1, "a") { true }!!
        val b = acquisitions.offer(2, "b") { true }!!
        assertEquals("a", acquisitions.take(a.ticket))
        assertEquals("b", acquisitions.take(b.ticket))
        assertNull(acquisitions.finished(b.ticket))
        acquisitions.offer(1, "later") { true }
        assertNotNull(acquisitions.finished(a.ticket))
    }

    @Test fun aCallbackBeforeRegistrationReturnsOwnsItsResource() {
        val a = acquisitions.offer(1, "a") { true }!!
        assertTrue(acquisitions.start(a.ticket) { true }.ready)
        assertEquals("a", acquisitions.take(a.ticket))
        assertNull(acquisitions.rejected(a.ticket))
        assertNull(acquisitions.take(a.ticket))
        assertNull(acquisitions.finished(a.ticket))
        assertTrue(acquisitions.offer(1, "next") { true }!!.acquire)
    }
}
