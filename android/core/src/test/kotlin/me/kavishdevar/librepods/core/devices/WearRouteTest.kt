package me.kavishdevar.librepods.core.devices

import android.bluetooth.BluetoothProfile.STATE_CONNECTED
import android.bluetooth.BluetoothProfile.STATE_CONNECTING
import android.bluetooth.BluetoothProfile.STATE_DISCONNECTED
import android.bluetooth.BluetoothProfile.STATE_DISCONNECTING
import org.junit.Assert.*
import org.junit.Test

class WearRouteTest {
    private val route = WearRoute()
    private val states = listOf(-1, STATE_CONNECTED, STATE_CONNECTING, STATE_DISCONNECTED, STATE_DISCONNECTING)

    @Test fun aBroadcastBeforeTheSystemCallCancelsStaleConnectedReplies() {
        for (state in listOf(STATE_DISCONNECTING, STATE_DISCONNECTED)) {
            route.clear()
            val request = checkNotNull(route.request(7, true))
            route.profileChanged(7, state)
            assertFalse(route.current(request))
            assertFalse(route.begin(request, STATE_CONNECTED))
            route.finish(request, true)
            assertEquals(WearRelease.NONE, route.releaseState(7))
            assertNull(route.request(7, false))
        }
    }

    @Test fun aLossMustMatchAnAcceptedDisconnectInTheSameSessionRegardlessOfOrder() {
        for (lossFirst in listOf(true, false)) for (accepted in listOf(true, false)) {
            route.clear()
            val request = checkNotNull(route.request(8, true))
            assertTrue(route.begin(request, STATE_CONNECTED))
            if (lossFirst) route.profileChanged(8, STATE_DISCONNECTED)
            assertEquals(if (lossFirst) WearRelease.IN_FLIGHT else WearRelease.NONE, route.releaseState(8))
            route.finish(request, accepted)
            if (!lossFirst) {
                route.profileChanged(7, STATE_DISCONNECTED)
                assertEquals(WearRelease.NONE, route.releaseState(8))
                route.profileChanged(8, STATE_DISCONNECTED)
            }
            assertEquals(WearRelease.NONE, route.releaseState(7))
            assertEquals(if (accepted) WearRelease.ACCEPTED else WearRelease.NONE, route.releaseState(8))
            assertEquals(accepted, route.request(8, false) != null)
            assertEquals(WearRelease.NONE, route.releaseState(8))
        }
    }

    @Test fun anIndependentReconnectConsumesTheGrantEvenIfTheSystemReplyComesLater() {
        for (late in listOf(true, false)) {
            route.clear()
            val request = checkNotNull(route.request(8, true))
            assertTrue(route.begin(request, STATE_CONNECTED))
            route.profileChanged(8, STATE_DISCONNECTING)
            if (!late) route.finish(request, true)
            route.profileChanged(8, STATE_CONNECTED)
            if (late) route.finish(request, true)
            route.profileChanged(8, STATE_DISCONNECTED)
            assertEquals(WearRelease.NONE, route.releaseState(8))
            assertNull(route.request(8, false))
        }
    }

    @Test fun onlyAnAcceptedReleaseOfAnActiveProfileAuthorizesASingleRestore() {
        for (before in states) for (after in states) for (accepted in listOf(true, false)) {
            route.clear()
            val release = checkNotNull(route.request(1, true))
            assertTrue(route.parked(1))
            assertFalse(route.parked(2))
            assertNull(route.request(1, true))
            val started = route.begin(release, before)
            assertEquals(before == STATE_CONNECTED, started)
            route.finish(release, accepted)
            assertFalse(route.begin(release, before))
            val restore = route.request(1, false)
            assertEquals(started && accepted, restore != null)
            assertFalse(route.parked(1))
            if (restore != null) {
                assertEquals(after == STATE_DISCONNECTED || after == STATE_DISCONNECTING, route.begin(restore, after))
                assertFalse(route.begin(restore, after))
            }
            assertNull(route.request(1, false))
        }
    }

    @Test fun noReleaseWhenAlreadyWornAgainBeforeTheProxyIsReady() {
        val query = checkNotNull(route.request(1, true))
        assertNull(route.request(1, false))
        assertFalse(route.current(query))
        assertFalse(route.begin(query, STATE_CONNECTED))
        assertNull(route.request(1, false))
    }

    @Test fun reinsertDuringDisconnectUsesTheResultEvenWhenItArrivesLater() {
        for (accepted in listOf(true, false)) {
            val release = checkNotNull(route.request(2, true))
            assertTrue(route.begin(release, STATE_CONNECTED))
            val resume = checkNotNull(route.request(2, false))
            route.finish(release, accepted)
            assertEquals(accepted, route.begin(resume, STATE_DISCONNECTED))
            assertNull(route.request(2, false))
        }
    }

    @Test fun anExplicitActionOrNewSessionInvalidatesLateResults() {
        for (reset in listOf(true, false)) {
            val release = checkNotNull(route.request(1, true))
            assertTrue(route.begin(release, STATE_CONNECTED))
            val resume = checkNotNull(route.request(1, false))
            if (reset) route.clear() else assertNull(route.request(2, false))
            route.finish(release, true)
            assertFalse(route.begin(resume, STATE_DISCONNECTED))
            assertNull(route.request(1, false))
            assertNull(route.request(2, false))
        }
    }

    @Test fun reRemovingBeforeRestorationKeepsTheOriginalGrantForTheNextInsertion() {
        val release = checkNotNull(route.request(1, true))
        assertTrue(route.begin(release, STATE_CONNECTED))
        route.finish(release, accepted = true)
        val first = checkNotNull(route.request(1, false))
        val again = checkNotNull(route.request(1, true))
        assertFalse(route.begin(first, STATE_DISCONNECTED))
        assertFalse(route.begin(again, STATE_DISCONNECTED))
        val latest = checkNotNull(route.request(1, false))
        assertTrue(route.begin(latest, STATE_DISCONNECTED))
    }

    @Test fun thousandsOfStaleProxiesCannotReviveAWithdrawnDisconnect() {
        val stale = List(20_000) {
            checkNotNull(route.request(5, true)).also { assertNull(route.request(5, false)) }
        }
        val latest = checkNotNull(route.request(5, true))
        for (item in stale.asReversed()) {
            assertFalse(route.begin(item, STATE_CONNECTED))
            route.finish(item, true)
        }
        assertTrue(route.begin(latest, STATE_CONNECTED))
        route.finish(latest, false)
        assertNull(route.request(5, false))
    }
}
