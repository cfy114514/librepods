package me.kavishdevar.librepods.services

import android.bluetooth.BluetoothProfile.A2DP
import android.bluetooth.BluetoothProfile.HEADSET
import android.bluetooth.BluetoothProfile.STATE_DISCONNECTED
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.withContext
import me.kavishdevar.librepods.core.bluetooth.MacAddress
import org.junit.After
import org.junit.Assert.*
import org.junit.Test

class ConnectedAudioCheckTest {
    private val scope = TestScope()
    private val a = MacAddress("02:00:00:00:00:01")
    private val b = MacAddress("02:00:00:00:00:02")
    private val observations = mutableListOf<Long>()
    private val links = AudioLinks(
        scope, { null }, scope.testScheduler::currentTime,
        observed = { _, _, evidence -> observations += evidence.observedAt }
    ) { _, _ -> error("No existing attachment to release") }
    private val check = links.deviceCheck
    private val status get() = check.status.value
    private val inspected = mutableListOf<MacAddress>()

    @After fun close() = scope.cancel()

    @Test fun coalescesTapsAndChecksEachPairOnceWithoutClearingOtherProfiles() {
        links.seed(A2DP, emptyList())
        links.seed(HEADSET, listOf(b))
        observations.clear()
        val results = CompletableDeferred<Set<MacAddress>>()
        check.start({ results.await() }) { address, current ->
            assertTrue(current())
            inspected += address
            ControlReport.NOT_LISTED
        }
        check.start({ error("second query") }) { _, _ -> error("second check") }
        assertEquals(AudioCheckStatus.CHECKING, status)
        scope.advanceTimeBy(500)
        results.complete(setOf(a))
        scope.runCurrent()
        assertTrue(links.attached(a, A2DP))
        assertTrue(links.attached(a, HEADSET))
        assertTrue(links.attached(b, HEADSET))
        assertEquals(listOf(0L, 0L), observations)
        assertEquals(listOf(a), inspected)
        assertEquals(AudioCheckStatus.NO_SERVICE, status)
    }

    @Test fun missingObservationsAreNeverReportedAsNoConnectedAudio() {
        check.start({ if (it == A2DP) emptySet() else null }) { _, _ -> error("no peer") }
        scope.runCurrent()
        assertEquals(AudioCheckStatus.INCOMPLETE, status)
        check.start({ throw SecurityException() }) { _, _ -> error("no permission") }
        scope.runCurrent()
        assertEquals(AudioCheckStatus.INCOMPLETE, status)
        check.start({ emptySet() }) { _, _ -> error("no peer") }
        scope.runCurrent()
        assertEquals(AudioCheckStatus.NO_AUDIO, status)
    }

    @Test fun timeoutOnOneProfileDoesNotPreventAValidLookupOnTheOther() {
        check.start({ if (it == A2DP) awaitCancellation() else setOf(a) }) { address, _ ->
            inspected += address
            ControlReport.NOT_LISTED
        }
        scope.advanceTimeBy(5_001)
        assertTrue(links.attached(a, HEADSET))
        assertFalse(links.attached(a, A2DP))
        assertEquals(listOf(a), inspected)
        assertEquals(AudioCheckStatus.INCOMPLETE, status)
    }

    @Test fun lossDuringReadRejectsLateSnapshotsForThatDeviceOnly() {
        val results = CompletableDeferred<Set<MacAddress>>()
        check.start({ results.await() }) { address, _ ->
            inspected += address
            ControlReport.NOT_LISTED
        }
        scope.runCurrent()
        links.changed(a, A2DP, STATE_DISCONNECTED)
        results.complete(setOf(a, b))
        scope.runCurrent()
        assertFalse(links.attached(a))
        assertTrue(links.attached(b))
        assertEquals(listOf(b), inspected)
        assertEquals(AudioCheckStatus.INCOMPLETE, status)
    }

    @Test fun forgettingThePairRevokesAnOutstandingServiceLookup() {
        val resume = CompletableDeferred<Unit>()
        check.start({ setOf(a) }) { _, current ->
            assertTrue(current())
            resume.await()
            assertFalse(current())
            ControlReport.UNKNOWN
        }
        scope.runCurrent()
        links.forget(a)
        resume.complete(Unit)
        scope.runCurrent()
        assertFalse(links.attached(a))
        assertEquals(AudioCheckStatus.INCOMPLETE, status)
    }

    @Test fun adapterResetRejectsPreviousSnapshotEvenAfterRestart() {
        val results = CompletableDeferred<Set<MacAddress>>()
        check.start({ withContext(NonCancellable) { results.await() } }) { _, _ -> error("stale") }
        scope.runCurrent()
        links.reset()
        assertEquals(AudioCheckStatus.IDLE, status)
        check.start({ emptySet() }) { _, _ -> error("stale again") }
        scope.runCurrent()
        results.complete(setOf(a))
        scope.runCurrent()
        assertFalse(links.attached(a))
        assertEquals(AudioCheckStatus.NO_AUDIO, status)
    }

    @Test fun failedDiscoveryOnOneDeviceDoesNotHideAResultOnAnother() {
        check.start({ setOf(a, b) }) { address, _ ->
            if (address == a) throw IllegalStateException()
            inspected += address
            ControlReport.NOT_LISTED
        }
        scope.runCurrent()
        assertEquals(listOf(b), inspected)
        assertEquals(AudioCheckStatus.INCOMPLETE, status)
    }

    @Test fun aBlockedBinderCallCannotKeepTheButtonDisabledOrPublishOverANewerResult() {
        val stalled = CompletableDeferred<Unit>()
        var stillValid = true
        check.start({ setOf(a) }) { _, current ->
            withContext(NonCancellable) {
                stalled.await()
                stillValid = current()
            }
            ControlReport.NOT_LISTED
        }
        scope.advanceTimeBy(22_000)
        assertEquals(AudioCheckStatus.INCOMPLETE, status)
        check.start({ emptySet() }) { _, _ -> error("empty") }
        scope.runCurrent()
        stalled.complete(Unit)
        scope.runCurrent()
        assertFalse(stillValid)
        assertEquals(AudioCheckStatus.NO_AUDIO, status)
    }

    @Test fun aNewProfileEventRetiresAnOldDiagnosis() {
        check.start({ emptySet() }) { _, _ -> error("empty") }
        scope.runCurrent()
        assertEquals(AudioCheckStatus.NO_AUDIO, status)
        links.changed(a, A2DP, android.bluetooth.BluetoothProfile.STATE_CONNECTED)
        assertEquals(AudioCheckStatus.IDLE, status)
    }

    @Test fun supportedPairNeverReportsMissingControlDuringRegistration() {
        check.start({ setOf(a, b) }) { address, _ ->
            if (address == b) ControlReport.AVAILABLE else ControlReport.NOT_LISTED
        }
        scope.runCurrent()
        assertEquals(AudioCheckStatus.IDLE, status)
    }
}
