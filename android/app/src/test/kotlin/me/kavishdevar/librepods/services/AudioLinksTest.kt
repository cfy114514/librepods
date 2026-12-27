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
import me.kavishdevar.librepods.data.HealthAudioProfile
import me.kavishdevar.librepods.data.HealthProfileEvidence
import me.kavishdevar.librepods.data.HealthProfileState
import org.junit.After
import org.junit.Assert.*
import org.junit.Test

class AudioLinksTest {
    private val scope = TestScope()
    private val a = MacAddress("AA:BB:CC:DD:EE:01")
    private val b = MacAddress("AA:BB:CC:DD:EE:02")
    private val active = mutableMapOf(a to 10L, b to 11L)
    private val released = mutableListOf<Pair<MacAddress, Long>>()
    private val reports = mutableListOf<Triple<MacAddress, HealthAudioProfile, HealthProfileEvidence>>()
    private val links = AudioLinks(
        scope, active::get, scope.testScheduler::currentTime,
        observed = { mac, kind, evidence -> reports.add(Triple(mac, kind, evidence)) }
    ) { address, id -> released += address to id }

    @Test fun profileBeforeDiscoveryKeepsItsOriginalAgeAndPeer() {
        scope.advanceTimeBy(4_000)
        links.changed(a, HEADSET, STATE_CONNECTED)
        links.seed(A2DP, listOf(a, a, b), observedAt = 300)
        links.seed(HEADSET, listOf(a), observedAt = 200)
        val calls = Triple(a, HealthAudioProfile.CALLS, HealthProfileEvidence(HealthProfileState.CONNECTED, 4_000))
        val media = Triple(a, HealthAudioProfile.MEDIA, HealthProfileEvidence(HealthProfileState.CONNECTED, 300))
        assertEquals(listOf(calls, media, media.copy(first = b)), reports)
        reports.clear()
        scope.advanceTimeBy(180_000)
        links.reportConnections(a)
        assertEquals(listOf(media, calls), reports)
        reports.clear()
        links.reportConnections(b)
        assertEquals(listOf(media.copy(first = b)), reports)
    }

    @Test fun absentForgottenOrResetConnectionsProduceNoInventedEvidence() {
        links.forget(a)
        links.seed(A2DP, listOf(a))
        links.seed(HEADSET, emptyList())
        links.changed(b, A2DP, -1)
        links.changed(b, -1, STATE_CONNECTED)
        links.reportConnections(a)
        links.reportConnections(b)
        assertTrue(reports.isEmpty())
        links.changed(a, A2DP, STATE_CONNECTED)
        links.changed(b, HEADSET, STATE_CONNECTED)
        reports.clear()
        links.forget(a)
        links.reportConnections(a)
        links.reset()
        links.reportConnections(b)
        assertTrue(reports.isEmpty())
    }

    @Test fun lateInitialQueryCannotReplaceEvenASameTickBroadcast() {
        links.changed(a, A2DP, STATE_DISCONNECTED)
        links.changed(a, HEADSET, STATE_CONNECTING)
        links.seed(A2DP, listOf(a))
        links.seed(HEADSET, listOf(a))
        links.reportConnections(a)
        assertEquals(listOf(HealthProfileState.DISCONNECTED, HealthProfileState.CONNECTING),
            reports.map { it.third.state })
        assertFalse(links.attached(a))
    }

    @Test fun onlyEvidenceAboutThisMediaProfileCanVetoAResume() {
        assertTrue(links.mayResumeA2dp(a))
        links.changed(a, HEADSET, STATE_DISCONNECTED)
        assertTrue(links.mayResumeA2dp(a))
        links.changed(a, A2DP, STATE_DISCONNECTING)
        assertFalse(links.mayResumeA2dp(a))
        assertTrue(links.mayResumeA2dp(b))
        links.changed(a, A2DP, STATE_DISCONNECTED)
        links.seed(A2DP, listOf(a, b))
        assertFalse(links.mayResumeA2dp(a))
        assertTrue(links.mayResumeA2dp(b))
        links.changed(a, A2DP, STATE_CONNECTING)
        assertFalse(links.mayResumeA2dp(a))
        links.changed(a, A2DP, STATE_CONNECTED)
        assertTrue(links.mayResumeA2dp(a))
        links.changed(a, A2DP, STATE_DISCONNECTED)
        assertFalse(links.mayResumeA2dp(a))
        links.reset()
        assertTrue(links.mayResumeA2dp(a))
    }

    @Test fun delayedServiceReportsNeedAudioOnThisExactPair() {
        links.seed(A2DP, listOf(a))
        links.seed(HEADSET, listOf(b))
        assertEquals(AccessoryDiscovery.PROFILE_CONNECTED, links.discovery(a, fromProfile = true))
        assertEquals(AccessoryDiscovery.SERVICES_WHILE_ATTACHED, links.discovery(a, fromProfile = false))
        links.forget(a)
        assertEquals(AccessoryDiscovery.BONDED, links.discovery(a, fromProfile = false))
        assertEquals(AccessoryDiscovery.BONDED, links.discovery(a, fromProfile = true))
        assertEquals(AccessoryDiscovery.SERVICES_WHILE_ATTACHED, links.discovery(b, fromProfile = false))
        links.changed(a, A2DP, STATE_CONNECTING)
        assertEquals(AccessoryDiscovery.BONDED, links.discovery(a, fromProfile = false))
        links.changed(a, HEADSET, STATE_CONNECTED)
        assertEquals(AccessoryDiscovery.SERVICES_WHILE_ATTACHED, links.discovery(a, fromProfile = false))
        links.reset()
        assertEquals(AccessoryDiscovery.BONDED, links.discovery(b, fromProfile = false))
    }

    @After fun cleanup() = scope.cancel()

    private fun waitFor(ms: Long = 3_000) {
        scope.advanceTimeBy(ms)
        scope.runCurrent()
    }

    private fun resume(
        address: MacAddress,
        owner: Long,
        detecting: Boolean = true,
        disconnectWhenNotWearing: Boolean = true,
        wearing: Boolean = true
    ) = links.resumeIfNeeded(address, owner, detecting, disconnectWhenNotWearing, wearing)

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

    @Test fun duplicateProfileLossCannotPostponeReleaseIndefinitely() {
        links.seed(A2DP, listOf(a))
        links.seed(HEADSET, emptyList())
        links.changed(a, A2DP, STATE_DISCONNECTED)
        repeat(29) {
            waitFor(100)
            links.changed(a, if (it % 2 == 0) HEADSET else A2DP, STATE_DISCONNECTED)
        }
        assertTrue(released.isEmpty())
        waitFor(100)
        assertEquals(listOf(a to 10L), released)
    }

    @Test fun droppingTheSecondProfileGetsItsOwnFullGracePeriod() {
        links.seed(A2DP, listOf(a))
        links.seed(HEADSET, listOf(a))
        links.changed(a, A2DP, STATE_DISCONNECTED)
        waitFor(2_999)
        links.changed(a, HEADSET, STATE_DISCONNECTED)
        waitFor(2_999)
        assertTrue(released.isEmpty())
        waitFor(1)
        assertEquals(listOf(a to 10L), released)
    }

    @Test fun missingStartupProxyIsNotProofOfDisconnection() {
        links.changed(a, A2DP, STATE_DISCONNECTED)
        waitFor()
        assertTrue(released.isEmpty())
        links.changed(a, HEADSET, STATE_DISCONNECTED)
        waitFor(2_999)
        assertTrue(released.isEmpty())
        waitFor(1)
        assertEquals(listOf(a to 10L), released)
    }

    @Test fun disconnectingIsNotTheSameAsAlreadyDisconnected() {
        links.seed(A2DP, listOf(a))
        links.seed(HEADSET, listOf(a))
        links.changed(a, HEADSET, STATE_DISCONNECTING)
        links.changed(a, A2DP, STATE_DISCONNECTED)
        waitFor(2_500)
        links.changed(a, HEADSET, STATE_DISCONNECTED)
        waitFor(2_500)
        assertTrue(released.isEmpty())
        waitFor(500)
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
        assertTrue(resume(a, 10L))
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

    @Test fun lateEmptySnapshotCompletesExpiredCheckForTheOriginalOwnerOnly() {
        links.seed(A2DP, listOf(a, b))
        links.changed(a, A2DP, STATE_DISCONNECTED)
        links.changed(b, A2DP, STATE_DISCONNECTED)
        waitFor(3_001)
        assertTrue(released.isEmpty())
        active[b] = 12L
        links.seed(HEADSET, emptyList())
        assertEquals(listOf(a to 10L), released)
        links.seed(HEADSET, emptyList())
        waitFor()
        assertEquals(1, released.size)
    }

    @Test fun lateConnectedSnapshotAndForgetBothCancelExpiredChecks() {
        links.seed(A2DP, listOf(a, b))
        links.changed(a, A2DP, STATE_DISCONNECTED)
        links.changed(b, A2DP, STATE_DISCONNECTED)
        waitFor(10_000)
        links.forget(b)
        assertEquals(listOf(a), links.seed(HEADSET, listOf(a, b)))
        waitFor()
        assertTrue(links.attached(a))
        assertFalse(links.attached(b))
        assertTrue(released.isEmpty())
    }

    @Test fun aLateSnapshotCannotReviveWorkAfterScopeCancellation() {
        links.changed(a, A2DP, STATE_DISCONNECTED)
        waitFor()
        scope.cancel()
        links.seed(HEADSET, emptyList())
        assertTrue(released.isEmpty())
    }

    @Test fun resumingAfterEarRemovalAllowsGraceForRecoveryButNotAnIndefiniteExemption() {
        links.seed(A2DP, listOf(a, b))
        links.seed(HEADSET, emptyList())
        links.park(a, 10L)
        links.park(b, 11L)
        links.changed(a, A2DP, STATE_DISCONNECTED)
        links.changed(b, A2DP, STATE_DISCONNECTED)
        waitFor(20_000)
        assertFalse(resume(a, 10L, wearing = false))
        assertTrue(released.isEmpty())
        assertTrue(resume(a, 10L))
        assertTrue(resume(b, 11L))
        waitFor(2_999)
        assertFalse(resume(a, 10L))
        links.changed(b, HEADSET, STATE_CONNECTED)
        assertTrue(released.isEmpty())
        waitFor(1)
        assertEquals(listOf(a to 10L), released)
    }

    @Test fun disablingEitherSettingRestoresAudioOnceEvenWithoutANewEarReport() {
        links.seed(A2DP, emptyList())
        links.seed(HEADSET, emptyList())
        links.park(a, 10L)
        links.park(b, 11L)
        assertTrue(resume(a, 10L, detecting = false, wearing = false))
        assertFalse(resume(a, 10L, detecting = false, wearing = false))
        assertTrue(resume(b, 11L, disconnectWhenNotWearing = false, wearing = false))
        links.changed(a, A2DP, STATE_CONNECTED)
        links.changed(b, HEADSET, STATE_CONNECTED)
        waitFor()
        assertTrue(released.isEmpty())
    }

    @Test fun staleEarEventsDoNotUnparkOrExemptANewLink() {
        links.seed(A2DP, emptyList())
        links.seed(HEADSET, emptyList())
        active[a] = 12L
        links.park(a, 12L)
        assertFalse(resume(a, 10L))
        links.park(a, 10L)
        links.changed(a, A2DP, STATE_DISCONNECTED)
        waitFor()
        assertTrue(released.isEmpty())
        assertTrue(resume(a, 12L))
        links.park(a, 10L)
        waitFor()
        assertEquals(listOf(a to 12L), released)
    }

    @Test fun automaticLinkThatOpensAfterTheLastProfileDropsIsRechecked() {
        active.clear()
        links.seed(A2DP, listOf(a, b))
        links.seed(HEADSET, emptyList())
        // Both requests passed admission. IO has not yet entered CONNECTING.
        assertTrue(links.attached(a))
        links.changed(a, A2DP, STATE_DISCONNECTED)
        links.changed(b, A2DP, STATE_DISCONNECTED)
        waitFor()
        active[a] = 10L
        active[b] = 11L
        links.connectedFromProfile(a, 10L)
        // b was opened manually or by a call and has no automatic completion.
        waitFor(2_999)
        assertTrue(released.isEmpty())
        waitFor(1)
        assertEquals(listOf(a to 10L), released)
    }

    @Test fun automaticCompletionCannotExtendAnEarlierDeadlineOrTargetAReplacement() {
        links.seed(HEADSET, emptyList())
        links.changed(a, A2DP, STATE_DISCONNECTED)
        links.changed(b, A2DP, STATE_DISCONNECTED)
        waitFor(2_500)
        active[b] = 12L
        links.connectedFromProfile(a, 10L)
        links.connectedFromProfile(b, 11L)
        waitFor(500)
        assertEquals(listOf(a to 10L), released)
        waitFor()
        assertEquals(1, released.size)
    }
}
