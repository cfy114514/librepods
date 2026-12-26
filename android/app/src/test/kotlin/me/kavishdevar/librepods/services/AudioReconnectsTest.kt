package me.kavishdevar.librepods.services

import android.bluetooth.BluetoothProfile.A2DP
import android.bluetooth.BluetoothProfile.HEADSET
import android.bluetooth.BluetoothProfile.STATE_CONNECTED
import android.bluetooth.BluetoothProfile.STATE_CONNECTING
import android.bluetooth.BluetoothProfile.STATE_DISCONNECTED
import android.bluetooth.BluetoothProfile.STATE_DISCONNECTING
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.withContext
import me.kavishdevar.librepods.core.bluetooth.MacAddress
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test

class AudioReconnectsTest {
    private val scope = TestScope()
    private val a = MacAddress("AA:BB:CC:DD:EE:01")
    private val b = MacAddress("AA:BB:CC:DD:EE:02")
    private val other = MacAddress("AA:BB:CC:DD:EE:03")
    private val audio = AudioReconnects(scope)
    private val cards get() = audio.cards.value
    private val launches = mutableListOf<MacAddress>()
    private var fallbacks = 0

    private fun request(address: MacAddress = a, result: AudioRequest = AudioRequest.Accepted) {
        audio.start(address, { launches.add(address); result }) { fallbacks++ }
    }

    @Before fun setup() {
        audio.refresh { setOf(a, b) }
        scope.runCurrent()
    }

    @After fun cleanup() = scope.cancel()

    @Test fun acceptsOnlyKnownAddressesAndKeepsOneOutstandingRequestPerHeadset() {
        repeat(100) { request(); request(other); request(b) }
        scope.runCurrent()
        assertEquals(listOf(a, b), launches)
        assertEquals(mapOf(a to Reconnect.Pending, b to Reconnect.Pending), cards)
        audio.changed(other, A2DP, STATE_CONNECTED)
        audio.changed(a, 999, STATE_CONNECTED)
        audio.changed(a, A2DP, STATE_DISCONNECTED)
        audio.changed(b, HEADSET, STATE_CONNECTED)
        assertEquals(mapOf(a to Reconnect.Pending, b to Reconnect.Ready), cards)
        audio.connected(a)
        scope.advanceTimeBy(40_000)
        assertTrue(cards.values.all { it == Reconnect.Ready })
        assertEquals(0, fallbacks)
    }

    @Test fun eitherProfileCanSucceedWhileTheOtherTimesOutOrGivesUp() {
        for (first in listOf(A2DP, HEADSET)) {
            val last = if (first == A2DP) HEADSET else A2DP
            for (result in listOf(STATE_CONNECTED, STATE_DISCONNECTED)) {
                request()
                scope.runCurrent()
                audio.changed(a, first, STATE_CONNECTING)
                audio.changed(a, last, STATE_CONNECTING)
                repeat(2) { audio.changed(a, first, STATE_DISCONNECTED) }
                audio.changed(a, last, STATE_DISCONNECTING)
                assertEquals(Reconnect.Pending, cards[a])
                audio.changed(a, last, result)
                val expected = if (result == STATE_CONNECTED) Reconnect.Ready else Reconnect.Failed
                assertEquals(expected, cards[a])
                audio.changed(a, last, STATE_DISCONNECTED)
                assertEquals(expected, cards[a])
            }
        }
        assertEquals(4, launches.size)
    }

    @Test fun noBroadcastFailsAtThirtySecondsAndAllowsAnImmediateRetry() {
        request()
        scope.advanceTimeBy(29_999)
        request()
        assertEquals(Reconnect.Pending, cards[a])
        scope.advanceTimeBy(1)
        scope.runCurrent()
        assertEquals(Reconnect.Failed, cards[a])
        request()
        scope.runCurrent()
        assertEquals(listOf(a, a), launches)
        audio.lost(b)
        assertEquals(Reconnect.Pending, cards[a])
        audio.lost(a)
        assertEquals(Reconnect.Failed, cards[a])
        audio.connected(a)
        assertEquals(Reconnect.Ready, cards[a])
    }

    @Test fun staleBinderResultCannotChangeTheNextAttemptOrTriggerAFallback() {
        val reply = CompletableDeferred<AudioRequest>()
        audio.start(a, { withContext(NonCancellable) { reply.await() } }) { fallbacks++ }
        scope.advanceTimeBy(30_001)
        assertEquals(Reconnect.Failed, cards[a])
        request()
        scope.runCurrent()
        reply.complete(AudioRequest.Revoked)
        scope.runCurrent()
        assertEquals(Reconnect.Pending, cards[a])
        assertEquals(0, fallbacks)
        audio.changed(a, A2DP, STATE_CONNECTED)
        assertEquals(Reconnect.Ready, cards[a])
    }

    @Test fun rejectionCanFallBackButAStaleSessionCannotAndRevokedAccessHidesTheButton() {
        request(result = AudioRequest.Rejected)
        scope.runCurrent()
        assertEquals(Reconnect.Failed, cards[a])
        request(result = AudioRequest.Obsolete)
        scope.runCurrent()
        assertEquals(Reconnect.Ready, cards[a])
        assertEquals(1, fallbacks)
        request(result = AudioRequest.Revoked)
        scope.runCurrent()
        assertFalse(a in cards)
        request()
        scope.runCurrent()
        assertEquals(2, fallbacks)
        assertEquals(3, launches.size)
    }

    @Test fun losingAuthorizationOrUnpairingCancelsOnlyThatDevice() {
        request()
        request(b)
        audio.refresh { setOf(b) }
        scope.runCurrent()
        assertEquals(mapOf(b to Reconnect.Pending), cards)
        audio.forget(b)
        scope.advanceTimeBy(30_001)
        assertTrue(cards.isEmpty())
        assertEquals(0, fallbacks)
    }

    @Test fun refreshCannotReinstateRevokedAccessOrRestoreOldResultsAfterShutdown() {
        repeat(3) { action ->
            val reply = CompletableDeferred<Set<MacAddress>>()
            audio.refresh { setOf(a, b) }
            scope.runCurrent()
            audio.refresh { withContext(NonCancellable) { reply.await() } }
            scope.runCurrent()
            when (action) {
                0 -> audio.refresh { setOf(b) }
                1 -> audio.forget(a)
                else -> audio.reset()
            }
            reply.complete(setOf(a))
            scope.runCurrent()
            assertFalse(a in cards)
            assertEquals(action < 2, b in cards)
        }
    }
}
