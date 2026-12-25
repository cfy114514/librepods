package me.kavishdevar.librepods.services

import android.bluetooth.BluetoothProfile.A2DP
import android.bluetooth.BluetoothProfile.HEADSET
import android.bluetooth.BluetoothProfile.STATE_CONNECTED
import android.bluetooth.BluetoothProfile.STATE_CONNECTING
import android.bluetooth.BluetoothProfile.STATE_DISCONNECTED
import android.bluetooth.BluetoothProfile.STATE_DISCONNECTING
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import me.kavishdevar.librepods.core.bluetooth.MacAddress
import org.junit.After
import org.junit.Assert.*
import org.junit.Test

class AudioLinksTest {
    private val scope = TestScope()
    private val a = MacAddress("AA:BB:CC:DD:EE:01")
    private val b = MacAddress("AA:BB:CC:DD:EE:02")
    private val active = mutableMapOf(a to 10L, b to 11L)
    private val released = mutableListOf<Pair<MacAddress, Long>>()
    private val links = AudioLinks(scope, active::get) { address, id -> released += address to id }

    @After fun cleanup() = scope.cancel()

    private fun waitFor(ms: Long = 3_000) {
        scope.advanceTimeBy(ms)
        scope.runCurrent()
    }

    @Test fun onlyTheLastProfileDroppingReleasesControlAfterGracePeriod() {
        links.seed(A2DP, listOf(a))
        links.seed(HEADSET, listOf(a))
        links.changed(a, A2DP, STATE_DISCONNECTED)
        waitFor()
        assertTrue(links.attached(a))
        links.changed(a, HEADSET, STATE_DISCONNECTING)
        waitFor()
        links.changed(a, HEADSET, STATE_DISCONNECTED)
        assertFalse(links.attached(a))
        waitFor(2_999)
        assertTrue(released.isEmpty())
        waitFor(1)
        assertEquals(listOf(a to 10L), released)
    }

    @Test fun fastProfileBounceDoesNotTearDownControl() {
        links.seed(HEADSET, emptyList())
        links.changed(a, A2DP, STATE_DISCONNECTED)
        waitFor(2_500)
        links.changed(a, HEADSET, STATE_CONNECTING)
        waitFor()
        links.changed(a, HEADSET, STATE_CONNECTED)
        links.changed(a, HEADSET, -1)
        assertTrue(links.attached(a))
        assertTrue(released.isEmpty())
    }

    @Test fun missingStartupProxyIsNotProofOfDisconnection() {
        links.changed(a, A2DP, STATE_DISCONNECTED)
        waitFor()
        assertTrue(released.isEmpty())
        links.changed(a, HEADSET, STATE_DISCONNECTED)
        waitFor()
        assertEquals(listOf(a to 10L), released)
    }

    @Test fun lateStartupSnapshotsRespectBroadcastsAndAclLoss() {
        links.changed(a, HEADSET, STATE_DISCONNECTED)
        links.forget(b)
        assertTrue(links.seed(HEADSET, listOf(a, b)).isEmpty())
        assertFalse(links.attached(a))
        assertFalse(links.attached(b))
        assertEquals(listOf(a), links.seed(A2DP, listOf(a, b)))
        assertTrue(links.seed(A2DP, listOf(a, b)).isEmpty())
        waitFor()
        assertTrue(released.isEmpty())
    }

    @Test fun earDetectionCanParkOnePairWithoutKeepingTheOther() {
        links.seed(HEADSET, emptyList())
        links.park(a, 10L)
        links.changed(a, A2DP, STATE_DISCONNECTED)
        links.changed(b, A2DP, STATE_DISCONNECTED)
        waitFor()
        assertEquals(listOf(b to 11L), released)
        links.unpark(a)
        links.changed(a, A2DP, STATE_CONNECTED)
        links.changed(a, A2DP, STATE_DISCONNECTED)
        waitFor()
        assertEquals(listOf(b to 11L, a to 10L), released)
    }

    @Test fun timersAndEarDetectionDoNotOutliveTheirLink() {
        links.seed(HEADSET, emptyList())
        links.changed(a, A2DP, STATE_DISCONNECTED)
        links.park(b, 11L)
        waitFor(50)
        active[a] = 12L
        active[b] = 13L
        links.changed(b, A2DP, STATE_DISCONNECTED)
        waitFor()
        assertEquals(listOf(b to 13L), released)
    }

    @Test fun adapterRestartOrUnpairCancelsOutstandingChecks() {
        links.seed(HEADSET, emptyList())
        links.changed(a, A2DP, STATE_DISCONNECTED)
        links.forget(a)
        waitFor()
        links.changed(b, A2DP, STATE_DISCONNECTED)
        links.reset()
        assertEquals(listOf(a), links.seed(HEADSET, listOf(a)))
        waitFor()
        assertTrue(released.isEmpty())
        assertFalse(links.attached(b))
    }
}
