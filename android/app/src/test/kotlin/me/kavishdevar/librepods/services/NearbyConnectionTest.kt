package me.kavishdevar.librepods.services

import android.media.AudioDeviceInfo
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import me.kavishdevar.librepods.core.bluetooth.MacAddress
import me.kavishdevar.librepods.core.data.apple.AccessoryState
import me.kavishdevar.librepods.core.devices.ConnectionState
import org.junit.After
import org.junit.Assert.*
import org.junit.Test

class NearbyConnectionTest {
    private val scope = TestScope()
    private var report = NearbyReport(3, ConnectionState.AVAILABLE, true, AccessoryState.Disconnected, true, -1)
    private var local = false
    private var query: CompletableDeferred<Boolean>? = null
    private var checks = 0
    private val opens = mutableListOf<Long>()
    private var bondDelay = 0L
    private val rule = NearbyConnection(
        scope, { report },
        hasLocalAudio = {
            checks++
            query?.await() ?: local
        },
        connect = { stillWanted ->
            scope.launch {
                kotlinx.coroutines.delay(bondDelay)
                if (stillWanted()) opens.add(scope.testScheduler.currentTime)
            }
        },
        now = { 10_000 + scope.testScheduler.currentTime }
    )

    @After fun cleanup() = scope.cancel()

    private fun observe(next: NearbyReport = report) {
        report = next
        rule.changed()
        scope.runCurrent()
    }

    private fun advance(ms: Long) {
        scope.advanceTimeBy(ms)
        scope.runCurrent()
    }

    @Test fun repeatedBleNeverPreemptsAndroidOrPushesTheDeadlineBack() {
        observe()
        repeat(2999) {
            advance(1)
            observe()
        }
        assertTrue(opens.isEmpty())
        advance(1)
        assertEquals(listOf(3000L), opens)
        assertEquals(0, checks)
        repeat(20) { advance(3000); observe() }
        assertEquals(1, opens.size)
    }

    @Test fun manualOrProfileConnectionWinsEvenAtTheLastMillisecond() {
        observe()
        advance(2999)
        observe(report.copy(connection = ConnectionState.CONNECTING))
        advance(10_000)
        observe(report.copy(connection = ConnectionState.CONNECTED, session = 4))
        advance(10_000)
        assertTrue(opens.isEmpty())
    }

    @Test fun lostProfileBroadcastCanRecoverIdleOnlyOnTheSamePhone() {
        observe()
        advance(2000)
        observe(report.copy(activity = AccessoryState.Idle))
        advance(1000)
        assertEquals(1, checks)
        assertTrue(opens.isEmpty())
        observe(report.copy(activity = AccessoryState.Disconnected))
        advance(2000)
        observe(report.copy(activity = AccessoryState.Idle))
        local = true
        advance(1000)
        assertEquals(2, checks)
        assertEquals(listOf(6000L), opens)
    }

    @Test fun localProofRequiresAnExactAudioOutput() {
        val owner = MacAddress("AA:BB:CC:DD:EE:FF")
        for (type in listOf(AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, AudioDeviceInfo.TYPE_BLUETOOTH_SCO,
            AudioDeviceInfo.TYPE_BLE_HEADSET)) {
            assertTrue(owner.matchesAudioOutput(type, "aa:bb:cc:dd:ee:ff"))
            assertFalse(owner.matchesAudioOutput(type, "AA:BB:CC:DD:EE:00"))
            assertFalse(owner.matchesAudioOutput(type, ""))
            assertFalse(owner.matchesAudioOutput(type, null))
        }
        assertFalse(owner.matchesAudioOutput(AudioDeviceInfo.TYPE_BUILTIN_SPEAKER, owner.value))
        assertFalse(owner.matchesAudioOutput(AudioDeviceInfo.TYPE_USB_HEADSET, owner.value))
    }

    @Test fun idleAloneAndOtherHostActivityCannotStartTheFallback() {
        local = true
        for (state in AccessoryState.entries.filterNot { it == AccessoryState.Disconnected }) {
            observe(report.copy(activity = state))
            advance(5000)
        }
        assertTrue(opens.isEmpty())
        for (state in AccessoryState.entries.filterNot { it == AccessoryState.Disconnected || it == AccessoryState.Idle }) {
            observe(report.copy(activity = AccessoryState.Disconnected))
            advance(2000)
            observe(report.copy(activity = state))
            advance(2000)
            assertTrue(opens.isEmpty())
        }
        assertEquals(0, checks)
    }

    @Test fun noLidAndTemporaryStateChangesAreNotAnObservedClose() {
        observe(report.copy(lidOpen = null))
        advance(1300)
        observe(report.copy(activity = AccessoryState.Idle))
        advance(500)
        observe(report.copy(activity = AccessoryState.Disconnected))
        advance(1200)
        assertEquals(listOf(3000L), opens)
    }

    @Test fun closingAfterOpeningAbortsAndTheNextOpeningGetsANewWindow() {
        observe()
        advance(1999)
        observe(report.copy(lidOpen = null))
        observe(report.copy(lidOpen = false))
        advance(3001)
        assertTrue(opens.isEmpty())
        observe(report.copy(lidOpen = true))
        advance(3000)
        assertEquals(listOf(8000L), opens)
    }

    @Test fun disablingAndExpiryCancelTheOldTicket() {
        observe()
        advance(1500)
        observe(report.copy(enabled = false))
        advance(3000)
        observe(report.copy(enabled = true))
        advance(2999)
        observe(report.copy(connection = ConnectionState.DISCONNECTED))
        advance(4000)
        assertTrue(opens.isEmpty())
        observe(report.copy(connection = ConnectionState.AVAILABLE, session = 4))
        advance(3000)
        assertEquals(1, opens.size)
    }

    @Test fun manualDisconnectCooldownIsPreserved() {
        observe(report.copy(lastDisconnected = 5_000L))
        advance(30_000)
        assertTrue(opens.isEmpty())
        observe(report.copy(connection = ConnectionState.DISCONNECTED))
        observe(report.copy(connection = ConnectionState.AVAILABLE))
        advance(3000)
        assertEquals(listOf(33_000L), opens)
    }

    @Test fun closingOrChangingSessionDuringBondLookupPreventsALateOpen() {
        bondDelay = 300
        observe()
        advance(3000)
        observe(report.copy(lidOpen = false))
        observe(report.copy(lidOpen = true))
        advance(3000)
        // The observer may lag behind the live state after a queued platform event.
        report = report.copy(session = 4)
        advance(300)
        assertTrue(opens.isEmpty())
    }

    @Test fun anotherHostCanTakeOverWhileTheAudioServiceIsAnswering() {
        query = CompletableDeferred()
        observe()
        observe(report.copy(activity = AccessoryState.Idle))
        advance(3000)
        assertEquals(1, checks)
        report = report.copy(activity = AccessoryState.Call)
        query!!.complete(true)
        scope.runCurrent()
        assertTrue(opens.isEmpty())
    }

    @Test fun allLateEligibilityCombinationsAreCheckedAtTheBondBoundary() {
        val flags = listOf(true, false)
        var cases = 0
        for (link in ConnectionState.entries) for (state in AccessoryState.entries)
            for (sameSession in flags) for (enabled in flags) for (recent in flags)
                for (lid in listOf(true, false, null)) for (audio in flags) {
                    val baseline = NearbyReport(9, ConnectionState.AVAILABLE, true, AccessoryState.Disconnected, true, -1)
                    var current = baseline
                    var beforeOpen: (suspend () -> Boolean)? = null
                    NearbyConnection(scope, { current }, { audio }, { beforeOpen = it }, { 10_000 }).changed()
                    advance(3000)
                    current = baseline.copy(
                        session = if (sameSession) 9 else 10,
                        connection = link,
                        activity = state,
                        enabled = enabled,
                        lastDisconnected = if (recent) 9000 else -1,
                        lidOpen = lid
                    )
                    var admitted: Boolean? = null
                    scope.launch { admitted = checkNotNull(beforeOpen).invoke() }
                    scope.runCurrent()
                    val expected = link == ConnectionState.AVAILABLE && enabled && !recent && lid != false &&
                        sameSession && (state == AccessoryState.Disconnected || (state == AccessoryState.Idle && audio))
                    assertEquals("$current, audio=$audio", expected, admitted)
                    cases++
                }
        assertEquals(1680, cases)
    }

    @Test fun removingThePairDropsTheWait() {
        observe()
        advance(2000)
        scope.cancel()
        advance(5000)
        assertTrue(opens.isEmpty())
    }
}
