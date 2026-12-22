package me.kavishdevar.librepods.core.devices

import org.junit.Assert.*
import org.junit.Test

class CallGesturesTest {
    private val requests = mutableListOf<CallGestures.Request<String>>()
    private val stops = mutableListOf<String>()
    private val calls = CallGestures<String>({ requests.add(it) }, { stops.add(it) })
    private val first = "A" to 1L

    @Test fun endingCallInvalidatesQueuedGestureAndSameOwnerNextCallIsIndependent() {
        calls.setRinging(true)
        calls.reconcile(listOf(first))
        val old = requests.single()
        calls.setRinging(false)
        assertFalse(calls.consume(old))
        calls.setRinging(true)
        calls.reconcile(listOf(first))
        assertFalse(calls.consume(old))
        assertTrue(calls.consume(requests.last()))
        assertFalse(calls.consume(requests.last()))
        assertEquals(listOf("A", "A"), stops)
    }

    @Test fun waitForExactlyOneWornDeviceAndStopOnlyTheOwner() {
        calls.reconcile(listOf(first))
        calls.setRinging(true)
        calls.reconcile(emptyList())
        val second = "B" to 3L
        calls.reconcile(listOf(first, second))
        assertTrue(requests.isEmpty())
        calls.reconcile(listOf(first))
        calls.reconcile(listOf(first))
        calls.reconcile(listOf(first, second))
        assertFalse(calls.consume(requests.single()))
        calls.reconcile(listOf(second))
        assertEquals("B", requests.last().owner)
        assertEquals(listOf("A"), stops)
    }

    @Test fun reconnectAndDisabledSettingInvalidateGesture() {
        calls.setRinging(true)
        calls.reconcile(listOf(first))
        calls.reconcile(listOf("A" to 2L))
        assertFalse(calls.consume(requests.first()))
        calls.reconcile(emptyList())
        assertFalse(calls.consume(requests.last()))
        assertEquals(2, stops.size)
    }
}
