package me.kavishdevar.librepods.core.devices

import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.Serializable
import kotlinx.serialization.cbor.Cbor
import me.kavishdevar.librepods.core.data.apple.HeadGestures
import org.junit.Assert.*
import org.junit.Test

@Serializable
private data class PreviousCallSettings(val headGesturesEnabled: Boolean)

class CallGesturesTest {
    @OptIn(ExperimentalSerializationApi::class)
    @Test fun upgradingPreservesTheMasterSwitchAndRoundTripsIndependentChoices() {
        val flags = listOf(true, false)
        for (master in flags) {
            val old = Cbor.encodeToByteArray(PreviousCallSettings.serializer(), PreviousCallSettings(master))
            val upgraded = Cbor.decodeFromByteArray(AppleSettings.serializer(), old)
            assertEquals(master, upgraded.headGesturesEnabled)
            assertEquals(HeadGestures.Both, upgraded.incomingCallGestures)
            for (nod in flags) for (shake in flags) {
                val chosen = upgraded.copy(incomingCallGestures = HeadGestures(nod, shake))
                val bytes = Cbor.encodeToByteArray(AppleSettings.serializer(), chosen)
                val saved = Cbor.decodeFromByteArray(AppleSettings.serializer(), bytes)
                assertEquals(chosen, saved)
                assertEquals(HeadGestures(master && nod, master && shake), saved.activeCallGestures)
            }
        }
    }

    @Test fun everyLegacyOptOutIsRespectedForTheOwnerOnly() {
        val mac = "00:11:22:33:44:55"
        val source = mapOf("mac_address" to mac)
        assertEquals(HeadGestures.Both, legacySettings(mac, source)?.activeCallGestures)
        for (key in listOf("head_gestures", "head_gestures_enabled", "head_gestures_answer_call")) {
            val settings = source + (key to false)
            assertEquals(HeadGestures.None, legacySettings(mac, settings)?.activeCallGestures)
            assertNull(legacySettings("00:11:22:33:44:56", settings))
        }
    }

    private val requests = mutableListOf<CallGestures.Request<String>>()
    private val stops = mutableListOf<String>()
    private val calls = CallGestures<String>({ requests.add(it) }, { stops.add(it) })
    private val first = CallGestures.Target("A", 1L, HeadGestures.Both)

    @Test fun endingCallInvalidatesQueuedGestureAndSameOwnerNextCallIsIndependent() {
        calls.setRinging(true)
        calls.reconcile(listOf(first))
        val old = requests.single()
        calls.setRinging(false)
        assertFalse(calls.consume(old, answer = true))
        calls.setRinging(true)
        calls.reconcile(listOf(first))
        assertFalse(calls.consume(old, answer = true))
        assertTrue(calls.consume(requests.last(), answer = true))
        assertFalse(calls.consume(requests.last(), answer = true))
        assertEquals(listOf("A", "A"), stops)
    }

    @Test fun waitForExactlyOneWornDeviceAndStopOnlyTheOwner() {
        calls.reconcile(listOf(first))
        calls.setRinging(true)
        calls.reconcile(emptyList())
        val second = first.copy(owner = "B", session = 3L)
        calls.reconcile(listOf(first, second))
        assertTrue(requests.isEmpty())
        calls.reconcile(listOf(first))
        calls.reconcile(listOf(first))
        calls.reconcile(listOf(first, second))
        assertFalse(calls.consume(requests.single(), answer = true))
        calls.reconcile(listOf(second))
        assertEquals("B", requests.last().target.owner)
        assertEquals(listOf("A"), stops)
    }

    @Test fun reconnectAndDisabledSettingInvalidateGesture() {
        calls.setRinging(true)
        calls.reconcile(listOf(first))
        calls.reconcile(listOf(first.copy(session = 2L)))
        assertFalse(calls.consume(requests.first(), answer = true))
        calls.reconcile(emptyList())
        assertFalse(calls.consume(requests.last(), answer = true))
        assertEquals(2, stops.size)
    }

    @Test fun changingEnabledDirectionsInvalidatesQueuedGesturesDuringTheSameRing() {
        calls.setRinging(true)
        calls.reconcile(listOf(first.copy(gestures = HeadGestures.None)))
        assertTrue(requests.isEmpty())
        calls.reconcile(listOf(first.copy(gestures = HeadGestures(nod = true, shake = false))))
        val previous = requests.single()
        assertFalse(calls.consume(previous, answer = false))
        assertTrue(calls.ringing)
        calls.reconcile(listOf(first.copy(gestures = HeadGestures(nod = false, shake = true))))
        val next = requests.last()
        assertNotSame(previous, next)
        assertFalse(calls.consume(previous, answer = true))
        assertFalse(calls.consume(next, answer = true))
        assertTrue(calls.consume(next, answer = false))
        assertFalse(calls.consume(next, answer = false))
        assertEquals(listOf("A", "A"), stops)
    }
}
