package me.kavishdevar.librepods.utils

import org.junit.Assert.*
import org.junit.Test

class CoalescedRequestsTest {
    private val requests = CoalescedRequests<Int, String>(setOf(1, 2))

    @Test fun activeCompletionRemainsDistinctFromPendingVersionAcrossLongOverflow() {
        requests.offer(1, "before overflow")
        // Reach the numeric boundary without issuing Long.MAX_VALUE requests.
        val slotsField = requests.javaClass.getDeclaredField("slots").apply { isAccessible = true }
        val slot = (slotsField.get(requests) as Map<*, *>)[1]!!
        slot.javaClass.getDeclaredField("version").apply { isAccessible = true }.setLong(slot, Long.MAX_VALUE)
        val old = requests.take(1)!!
        requests.offer(1, "after overflow")
        assertFalse(requests.isCurrent(old))
        assertNull(requests.take(1))
        assertFalse(requests.finished(old))
        val fresh = requests.take(1)!!
        assertEquals(Long.MIN_VALUE, fresh.version)
        assertEquals("after overflow", fresh.value)
        assertFalse(requests.finished(old))
        assertTrue(requests.finished(fresh))
    }

    @Test fun aHundredThousandRequestsReuseOneBatchAndKeepLatestValue() {
        val first = requests.offer(1, "first")
        repeat(100_000) { val next = requests.offer(1, "latest-$it"); assertFalse(next.created); assertEquals(first.ticket, next.ticket) }
        val work = requests.take(1)!!; assertEquals("latest-99999", work.value); assertTrue(requests.isCurrent(work)); assertTrue(requests.finished(work))
    }
    @Test fun requestsDuringActiveWorkDoNotCreateAnotherActiveDelivery() {
        requests.offer(1, "old"); val old = requests.take(1)!!
        repeat(500) { assertFalse(requests.offer(1, "new-$it").created) }
        assertNull(requests.take(1)); assertFalse(requests.isCurrent(old)); assertFalse(requests.finished(old))
        val latest = requests.take(1)!!; assertEquals("new-499", latest.value); assertTrue(requests.finished(latest))
    }
    @Test fun oldDuplicateCompletionCannotFinishTheNewActiveVersion() {
        requests.offer(1, "old"); val old = requests.take(1)!!; requests.offer(1, "new"); assertFalse(requests.finished(old))
        val next = requests.take(1)!!; assertFalse(requests.finished(old)); assertTrue(requests.isCurrent(next)); assertTrue(requests.finished(next))
    }
    @Test fun expiryInvalidatesEnteredWorkAndCreatesANewResourceTicket() {
        val first = requests.offer(1, "old"); val old = requests.take(1)!!
        assertTrue(requests.expire(first.ticket)); assertFalse(requests.isCurrent(old)); val next = requests.offer(1, "new")
        assertTrue(next.created); assertNotEquals(first.ticket, next.ticket); assertFalse(requests.finished(old)); assertFalse(requests.expire(first.ticket))
        assertEquals("new", requests.take(1)!!.value)
    }
    @Test fun independentKnownKeysRetainTheirOwnLatestRequest() {
        requests.offer(1, "battery"); requests.offer(2, "noise"); val a = requests.take(1)!!
        requests.offer(2, "latest-noise"); assertTrue(requests.isCurrent(a)); assertEquals("latest-noise", requests.take(2)!!.value)
    }
    @Test fun finishingAnIdleBatchAllowsTheNextBroadcastToAcquireItsOwnResource() {
        val first = requests.offer(1, "old"); val work = requests.take(1)!!; assertTrue(requests.finished(work)); assertFalse(requests.finished(work))
        val next = requests.offer(1, "new"); assertTrue(next.created); assertNotEquals(first.ticket, next.ticket)
    }
    @Test fun duplicateTakeAndExpiredPendingWorkAreIgnored() {
        requests.offer(1, "old"); val work = requests.take(1)!!; assertNull(requests.take(1)); assertTrue(requests.finished(work)); assertNull(requests.take(1))
        val pending = requests.offer(2, "pending"); assertTrue(requests.expire(pending.ticket)); assertNull(requests.take(2))
    }
    @Test fun unknownKeysCannotGrowTheBatchRegistry() {
        try { requests.offer(3, "invalid"); fail("Unknown key accepted") } catch (_: IllegalArgumentException) {}
        assertNull(requests.take(3)); assertTrue(requests.offer(1, "valid").created)
    }
}
