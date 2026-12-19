package me.kavishdevar.librepods.services

import org.junit.Assert.*
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

class AudioProfileOwnershipTest {
    private val a2dp = 2
    private val headset = 1
    private val peer = "AA:BB:CC:DD:EE:FF"
    private fun policy() = AudioProfileOwnership(setOf(a2dp, headset)).apply { select(peer) }

    private val state = policy()

    private fun releaseProfile(profile: Int, accepted: Boolean = true) {
        val release = state.beginRelease(peer, restorable = true)!!
        state.recordReleased(release, profile, accepted)
    }

    @Test fun passiveFirstBatteryAndEarReportsCannotClaimAudio() {
        repeat(100_000) { assertNull(state.beginRestore(peer)) }
        assertFalse(state.hasReleased(peer))
    }

    @Test fun rejectedReleaseNeverGrantsReconnect() {
        releaseProfile(a2dp, accepted = false)
        assertNull(state.beginRestore(peer))
    }

    @Test fun restoreOnlyIncludesProfilesTheApplicationActuallyReleased() {
        releaseProfile(headset)
        val restore = state.beginRestore(peer)!!
        assertEquals(setOf(headset), restore.profiles)
        assertEquals(setOf(headset), restore.releasedProfiles)
        assertFalse(state.withCurrent(restore, a2dp) { fail("Must preserve disabled media audio") })
        assertTrue(state.withCurrent(restore, headset) { state.recordRestored(restore, headset) })
        assertNull(state.beginRestore(peer))
    }

    @Test fun distinctProfileIdsRetainIndependentRestoreGrants() {
        val profiles = linkedSetOf(Int.MIN_VALUE, 0, 64, Int.MAX_VALUE)
        val owner = AudioProfileOwnership(profiles).apply { select(peer) }
        val release = owner.beginRelease(peer, restorable = true)!!
        owner.recordReleased(release, Int.MIN_VALUE, accepted = true)
        owner.recordReleased(release, 64, accepted = true)
        owner.recordReleased(release, 128, accepted = true)
        val restore = owner.beginRestore(peer)!!
        assertEquals(listOf(Int.MIN_VALUE, 64), restore.profiles.toList())
        assertEquals(restore.profiles, restore.releasedProfiles)
        assertTrue(owner.withCurrent(restore, Int.MIN_VALUE) { owner.recordRestored(restore, Int.MIN_VALUE) })
        assertFalse(owner.withCurrent(restore, Int.MIN_VALUE) { fail("Cleared profile ran again") })
        assertTrue(owner.withCurrent(restore, 64) {})
        assertFalse(owner.withCurrent(restore, 0) { fail("Another profile borrowed a restore grant") })
    }

    @Test fun socketDropKeepsAcceptedForbiddenPoliciesButInvalidatesOldCallbacks() {
        releaseProfile(a2dp)
        val oldRestore = state.beginRestore(peer)!!
        state.socketClosed()
        assertFalse(state.withCurrent(oldRestore, a2dp) { fail("Old reader must not restore") })
        assertTrue(state.hasReleased(peer.lowercase()))
        assertEquals(setOf(a2dp), state.beginRestore(peer)!!.profiles)
    }

    @Test fun socketDropNeverKeepsAnUnfulfilledAutomaticClaim() {
        state.claim(peer)
        state.socketClosed()
        assertNull(state.beginRestore(peer))
    }

    @Test fun ownershipLossRevokesReleaseAndBlocksFurtherPassiveReleases() {
        releaseProfile(a2dp)
        val restore = state.beginRestore(peer)!!
        state.revoke(lost = true)
        assertFalse(state.allowsMediaControl(peer))
        assertFalse(state.withCurrent(restore, a2dp) { fail("Other device owns audio") })
        assertNull(state.beginRelease(peer, true))
        assertNull(state.beginRestore(peer))
        assertFalse(state.hasReleased(peer))
        val relinquish = state.beginRelease(peer, false)!!
        assertNull(state.beginRestore(peer))
        assertTrue(state.withCurrent(relinquish, headset) {})
    }

    @Test fun realLocalConnectionOrExplicitClaimCanEndOwnershipLoss() {
        state.revoke(lost = true)
        state.localProfileConnected("11:22:33:44:55:66", a2dp)
        assertNull(state.beginRelease(peer, true))
        state.localProfileConnected(peer, a2dp)
        assertTrue(state.allowsMediaControl(peer))
        assertNotNull(state.beginRelease(peer, true))
        state.revoke(lost = true)
        state.claim(peer)
        assertEquals(setOf(a2dp, headset), state.beginRestore(peer)!!.profiles)
    }

    @Test fun explicitReconnectSupersedesRestoresAndDisconnectSupersedesExplicitReconnect() {
        state.claim(peer)
        val restore = state.beginRestore(peer)!!
        val manual = state.beginExplicitConnect(peer)
        assertFalse(state.isCurrent(restore))
        assertTrue(state.withCurrent(manual, a2dp) {})
        state.revoke()
        assertFalse(state.withCurrent(manual, headset) { fail("Late connect after user disconnect") })
        assertNull(state.beginRestore(peer))
    }

    @Test fun puttingEarphonesBackInBeforeProfileCallbackCancelsThePendingRelease() {
        val release = state.beginRelease(peer, true)!!
        assertNull(state.beginRestore(peer))
        assertFalse(state.withCurrent(release, a2dp) { fail("Superseded release must not forbid audio") })
        state.recordReleased(release, a2dp, true)
        assertNull(state.beginRestore(peer))
    }

    @Test fun firstPassiveReportCannotCancelTheManualAudioConnectionItFollows() {
        val manual = state.beginExplicitConnect(peer)
        assertNull(state.beginRestore(peer))
        assertTrue(state.withCurrent(manual, a2dp) {})
        assertTrue(state.withCurrent(manual, headset) {})
    }

    @Test fun disablingAutomaticClaimInvalidatesItsCallbackButKeepsAcceptedRelease() {
        state.claim(peer)
        releaseProfile(a2dp)
        val restore = state.beginRestore(peer)!!
        state.cancelClaim()
        assertFalse(state.isCurrent(restore))
        assertEquals(setOf(a2dp), state.beginRestore(peer)!!.profiles)
        val manual = state.beginExplicitConnect(peer)
        state.cancelClaim()
        assertTrue(state.isCurrent(manual))
    }

    @Test fun wrongPeerAndChangedSelectionInvalidatePendingOperations() {
        state.claim(peer)
        val restore = state.beginRestore(peer)!!
        assertNull(state.beginRestore("11:22:33:44:55:66"))
        assertTrue(state.isCurrent(restore))
        state.select("11:22:33:44:55:66")
        assertFalse(state.withCurrent(restore, a2dp) { fail("Must not act for the previous earphones") })
        assertFalse(state.hasReleased(peer))
    }

    @Test fun expiredBleClaimCannotRestoreUnreleasedProfiles() {
        state.claim(peer)
        val restore = state.beginRestore(peer)!!
        state.expireClaim()
        assertFalse(state.withCurrent(restore, a2dp) { fail("Expired presence must not grant a connection") })
        assertFalse(state.withCurrent(restore, headset) { fail("Expired presence must not grant a connection") })
        assertNull(state.beginRestore(peer))
    }

    @Test fun expiredBleClaimPreservesAcceptedPolicyRelease() {
        state.claim(peer)
        releaseProfile(a2dp)
        val restore = state.beginRestore(peer)!!
        state.expireClaim()
        assertTrue(state.withCurrent(restore, a2dp) {})
        assertFalse(state.withCurrent(restore, headset) { fail("Only the accepted release may restore") })
        assertEquals(setOf(a2dp), state.beginRestore(peer)!!.profiles)
    }

    @Test fun expiredBleClaimPreservesManualSelectionBeforeAdmission() {
        state.claim(peer)
        val selection = state.captureSelection(peer)!!
        state.expireClaim()
        val manual = state.beginExplicitConnectIfCurrent(selection)!!
        assertTrue(state.withCurrent(manual, a2dp) {})
    }

    @Test fun expiredBlePresencePreservesExplicitRequestButRealDisconnectRevokesIt() {
        val manual = state.beginExplicitConnect(peer)
        state.expireClaim()
        assertTrue(state.withCurrent(manual, a2dp) {})
        assertTrue(state.withCurrent(manual, headset) {})
        state.socketClosed()
        assertFalse(state.withCurrent(manual, a2dp) { fail("A real disconnect must revoke old work") })
    }

    @Test fun passiveClaimCannotReplaceQueuedManualAudio() {
        val manual = state.beginExplicitConnect(peer)
        state.claim(peer.lowercase())
        assertTrue(state.withCurrent(manual, a2dp) {})
        assertTrue(state.withCurrent(manual, headset) {})
    }

    @Test fun manualProtectsEveryReservedProfileUntilAllWorkFinishes() {
        val manual = state.beginExplicitConnect(peer)
        state.completeExplicitProfile(manual, a2dp)
        assertFalse(state.withCurrent(manual, a2dp) { fail("Completed profile cannot run twice") })
        assertFalse(state.claim(peer))
        assertNull(state.beginRestore(peer))
        assertTrue(state.withCurrent(manual, headset) {})
        state.completeExplicitProfile(manual, headset)
        assertFalse(state.isCurrent(manual))
        assertTrue(state.claim(peer))
        assertEquals(setOf(a2dp, headset), state.beginRestore(peer)!!.profiles)
    }

    @Test fun ordinaryCompletionPreservesSelectionAndMediaButNotExplicitTicket() {
        val manual = state.beginExplicitConnect(peer)
        val selection = state.captureSelection(peer)!!
        val media = state.captureMedia(peer)!!
        state.completeExplicitProfile(manual, a2dp)
        state.completeExplicitProfile(manual, headset)
        assertFalse(state.isCurrent(manual))
        assertTrue(state.isCurrentMedia(media))
        assertNotNull(state.beginExplicitConnectIfCurrent(selection))
    }

    @Test fun unsuccessfulExplicitWorkCanRetireWithoutEverPublishingControl() {
        val failed = state.beginExplicitConnect(peer)
        // Terminal completion also represents lookup rejection or a denied profile.
        state.completeExplicitProfile(failed, a2dp)
        state.completeExplicitProfile(failed, headset)
        assertTrue(state.claim(peer))
        assertNotNull(state.beginRestore(peer))
    }

    @Test fun timeoutRetiresLateActionsAndAllowsAFreshClaim() {
        val timedOut = state.beginExplicitConnect(peer)
        val media = state.captureMedia(peer)!!
        state.abandonExplicitConnect(timedOut)
        assertFalse(state.withCurrent(timedOut, a2dp) { fail("Late callback after timeout") })
        assertFalse(state.withCurrent(timedOut, headset) { fail("Late callback after timeout") })
        assertTrue(state.isCurrentMedia(media))
        assertTrue(state.claim(peer))
        assertNotNull(state.beginRestore(peer))
    }

    @Test fun duplicateAndStaleCompletionsCannotReleaseANewerManualRequest() {
        val old = state.beginExplicitConnect(peer)
        val current = state.beginExplicitConnect(peer)
        state.completeExplicitProfile(old, a2dp)
        state.completeExplicitProfile(old, headset)
        state.abandonExplicitConnect(old)
        state.completeExplicitProfile(current, a2dp)
        state.completeExplicitProfile(current, a2dp)
        state.completeExplicitProfile(current, 999)
        assertFalse(state.claim(peer))
        assertTrue(state.withCurrent(current, headset) {})
        state.completeExplicitProfile(current, headset)
        assertTrue(state.claim(peer))
    }

    @Test fun automaticTakeoverCannotSupersedeActiveUserWork() {
        val manual = state.beginExplicitConnect(peer)
        val selection = state.captureSelection(peer)!!
        assertNull(state.beginExplicitConnectIfCurrent(selection, userInitiated = false))
        assertTrue(state.withCurrent(manual, a2dp) {})
        assertTrue(state.withCurrent(manual, headset) {})
        state.abandonExplicitConnect(manual)
        assertNotNull(state.beginExplicitConnectIfCurrent(selection, userInitiated = false))
    }

    @Test fun userCanSupersedeAutomaticWorkAndAutomaticWorkCanReplaceAutomaticWork() {
        val first = state.beginExplicitConnectIfCurrent(state.captureSelection(peer)!!, userInitiated = false)!!
        val second = state.beginExplicitConnectIfCurrent(state.captureSelection(peer)!!, userInitiated = false)!!
        assertFalse(state.isCurrent(first))
        val manual = state.beginExplicitConnect(peer)
        assertFalse(state.isCurrent(second))
        state.completeExplicitProfile(second, a2dp)
        state.abandonExplicitConnect(second)
        assertFalse(state.claim(peer))
        assertTrue(state.withCurrent(manual, headset) {})
    }

    @Test fun freshPassiveClaimCanReplaceAutomaticRequestWhoseSourceExpired() {
        val automatic = state.beginExplicitConnectIfCurrent(state.captureSelection(peer)!!, userInitiated = false)!!
        state.expireClaim()
        assertTrue(state.claim(peer))
        assertFalse(state.isCurrent(automatic))
        state.abandonExplicitConnect(automatic)
        assertEquals(setOf(a2dp, headset), state.beginRestore(peer)!!.profiles)
    }

    @Test fun atomicUserAdmissionSurvivesPassiveClaimButRejectsChangedSelectionOrSource() {
        state.claim(peer)
        val manual = state.beginExplicitConnectIfSelected(peer.lowercase())!!
        assertTrue(state.withCurrent(manual, a2dp) {})
        assertNull(state.beginExplicitConnectIfSelected(peer, valid = { false }))
        assertTrue(state.isCurrent(manual))
        state.select("11:22:33:44:55:66")
        assertNull(state.beginExplicitConnectIfSelected(peer))
        assertFalse(state.isCurrent(manual))
    }

    @Test fun actualRetirementStillWinsOverActiveUserAndLateCompletion() {
        val retirements: List<(AudioProfileOwnership) -> Unit> = listOf(
            { it.socketClosed() }, { it.revoke() }, { it.revoke(lost = true) },
            { it.select("11:22:33:44:55:66") }, { it.beginRelease(peer, restorable = false) }
        )
        for (retire in retirements) {
            val state = policy()
            val manual = state.beginExplicitConnect(peer)
            retire(state)
            state.completeExplicitProfile(manual, a2dp)
            state.abandonExplicitConnect(manual)
            assertFalse(state.withCurrent(manual, headset) { fail("Retired user operation") })
        }
    }

    private fun assertLateBinderRejected(
        ticket: AudioProfileOwnership.Ticket,
        waitSeconds: Long = 1,
        holdSeconds: Long = 3,
        retire: () -> Unit,
        beforeBinderReturns: () -> Unit = {},
        onBinderReturn: () -> Unit = {}
    ) {
        val entered = CountDownLatch(1)
        val complete = CountDownLatch(1)
        val workers = Executors.newFixedThreadPool(2)
        try {
            val blocked = workers.submit<Boolean> {
                state.withCurrent(ticket, a2dp) {
                    entered.countDown()
                    assertTrue("Binder was never released", complete.await(holdSeconds, TimeUnit.SECONDS))
                    onBinderReturn()
                }
            }
            assertTrue("Binder was never entered", entered.await(waitSeconds, TimeUnit.SECONDS))
            workers.submit(retire).get(500, TimeUnit.MILLISECONDS)
            beforeBinderReturns()
            complete.countDown()
            assertFalse("Retired Binder result was accepted", blocked.get(waitSeconds, TimeUnit.SECONDS))
        } finally {
            complete.countDown()
            workers.shutdownNow()
        }
    }

    @Test fun timeoutDoesNotWaitForBinderAndRejectsItsLateContinuation() {
        val manual = state.beginExplicitConnect(peer)
        assertLateBinderRejected(manual, retire = { state.abandonExplicitConnect(manual) })
        assertFalse(state.withCurrent(manual, headset) { fail("Timed-out headset request") })
        assertTrue(state.claim(peer))
    }

    @Test fun failedRestoreAndInvalidSocketKeepReleaseForAValidRetry() {
        releaseProfile(a2dp)
        val restore = state.beginRestore(peer)!!
        assertFalse(state.withCurrent(restore, a2dp, valid = { false }) { fail("Socket closed") })
        assertTrue(state.hasReleased(peer))
        val retry = state.beginRestore(peer)!!
        assertFalse(state.isCurrent(restore))
        assertTrue(state.withCurrent(retry, a2dp) { state.recordRestored(retry, a2dp) })
        assertFalse(state.hasReleased(peer))
    }

    @Test fun removingEarphonesCancelsPendingAutomaticPlayWithoutLosingReleaseOrManualConnect() {
        releaseProfile(a2dp)
        val restore = state.beginRestore(peer)!!
        state.cancelPendingRestore()
        assertFalse(state.isCurrent(restore))
        assertTrue(state.hasReleased(peer))
        val manual = state.beginExplicitConnect(peer)
        state.cancelPendingRestore()
        assertTrue(state.isCurrent(manual))
    }

    @Test fun revocationDoesNotWaitForEnteredBinderAndRejectsItsLateCompletion() {
        state.claim(peer)
        val restore = state.beginRestore(peer)!!
        assertLateBinderRejected(restore, waitSeconds = 5, holdSeconds = 5,
            retire = { state.revoke(lost = true) },
            beforeBinderReturns = { assertFalse(state.isCurrent(restore)) },
            onBinderReturn = { state.recordRestored(restore, a2dp) })
        assertFalse(state.withCurrent(restore, headset) { fail("Revoked callback") })
    }

    private fun pendingReleaseScenario(accepted: Boolean, invalidate: (AudioProfileOwnership) -> Unit = {}) {
        val state = policy()
        val release = state.beginRelease(peer, true)!!
        val entered = CountDownLatch(1)
        val complete = CountDownLatch(1)
        val workers = Executors.newFixedThreadPool(2)
        try {
            val pending = workers.submit<Boolean> {
                state.withCurrent(release, a2dp) {
                    state.applyReleasePolicy(release, a2dp) {
                        entered.countDown()
                        assertTrue(complete.await(3, TimeUnit.SECONDS))
                        accepted
                    }
                }
            }
            assertTrue(entered.await(1, TimeUnit.SECONDS))
            val restore = state.beginRestore(peer)!!
            assertEquals(setOf(a2dp), restore.profiles)
            assertEquals(setOf(a2dp), restore.releasedProfiles)
            assertFalse(state.hasReleased(peer)) // A pending write grants nothing yet.
            invalidate(state)
            val restoreRan = java.util.concurrent.atomic.AtomicBoolean()
            val resumed = workers.submit<Boolean> {
                state.withCurrent(restore, a2dp) {
                    restoreRan.set(true)
                    state.recordRestored(restore, a2dp)
                }
            }
            assertFalse(restoreRan.get())
            complete.countDown()
            assertFalse(pending.get(1, TimeUnit.SECONDS))
            val mayRestore = accepted && state.isCurrent(restore)
            assertEquals(mayRestore, resumed.get(1, TimeUnit.SECONDS))
            assertEquals(mayRestore, restoreRan.get())
            assertFalse(state.hasReleased(peer))
        } finally { complete.countDown(); workers.shutdownNow() }
    }

    @Test fun returningDuringAcceptedPolicyWriteRestoresOnlyAfterItsResult() = pendingReleaseScenario(true)
    @Test fun returningDuringRejectedPolicyWriteCannotClaimAudio() = pendingReleaseScenario(false)
    @Test fun ownershipLossDuringEnteredReleaseCannotAuthorizeReconnect() = pendingReleaseScenario(true) { it.revoke(true) }
    @Test fun peerChangeAndReturnCannotBorrowAnEnteredOldRelease() = pendingReleaseScenario(true) {
        it.select("11:22:33:44:55:66"); it.select(peer)
    }

    @Test fun policyWriteFailureClearsPendingGrant() {
        val release = state.beginRelease(peer, true)!!
        assertThrows(IllegalStateException::class.java) {
            state.applyReleasePolicy(release, a2dp) { throw IllegalStateException("Binder failure") }
        }
        assertNull(state.beginRestore(peer))
    }

    @Test fun selectionReturnsWhileBinderIsBlockedAndInvalidatesQueuedOldProfile() {
        val ticket = state.beginExplicitConnect(peer)
        assertLateBinderRejected(ticket,
            retire = { state.select("11:22:33:44:55:66") },
            beforeBinderReturns = { assertFalse(state.isCurrent(ticket)) })
        assertFalse(state.withCurrent(ticket, headset) { fail("Old headset callback") })
    }

    @Test fun invalidatedLookupNeverEntersOrRegistersAPolicyWrite() {
        val ticket = state.beginRelease(peer, true)!!
        state.beginRestore(peer)
        assertFalse(state.applyReleasePolicy(ticket, a2dp) { fail("No policy entry after query became stale"); true })
        assertNull(state.beginRestore(peer))
    }

    @Test fun socketLossKeepsAcceptedEnteredReleaseForLaterValidReconnect() {
        val ticket = state.beginRelease(peer, true)!!
        assertTrue(state.applyReleasePolicy(ticket, a2dp) { state.socketClosed(); true })
        assertTrue(state.hasReleased(peer))
        assertEquals(setOf(a2dp), state.beginRestore(peer)!!.releasedProfiles)
    }

    @Test fun explicitConnectSupersedesLateReleaseWithoutKeepingAutomaticGrant() {
        val ticket = state.beginRelease(peer, true)!!
        assertTrue(state.applyReleasePolicy(ticket, a2dp) { state.beginExplicitConnect(peer); true })
        assertFalse(state.hasReleased(peer))
        assertNull(state.beginRestore(peer))
    }

    @Test fun aNonRestorablePolicyWriteNeverOffersOrGrantsARestoreWhileInFlight() {
        val release = state.beginRelease(peer, restorable = false)!!
        assertTrue(state.applyReleasePolicy(release, a2dp) {
            assertNull(state.beginRestore(peer))
            assertFalse(state.hasReleased(peer))
            true
        })
        assertFalse(state.isCurrent(release))
        assertFalse(state.hasReleased(peer))
        assertNull(state.beginRestore(peer))
    }

    @Test fun aRestoreWithAcceptedAndPendingReleasesChecksEachProfileAtExecution() {
        releaseProfile(a2dp)
        val release = state.beginRelease(peer, restorable = true)!!
        lateinit var restore: AudioProfileOwnership.Ticket
        assertTrue(state.applyReleasePolicy(release, headset) {
            restore = state.beginRestore(peer)!!
            assertEquals(listOf(a2dp, headset), restore.profiles.toList())
            assertEquals(restore.profiles, restore.releasedProfiles)
            assertTrue(state.withCurrent(restore, a2dp) {})
            assertFalse(state.withCurrent(restore, headset) { fail("A pending write cannot restore audio yet") })
            true
        })
        assertTrue(state.withCurrent(restore, headset) { state.recordRestored(restore, headset) })
        assertFalse(state.withCurrent(restore, headset) { fail("Completed profile no longer has a grant") })
        assertTrue(state.withCurrent(restore, a2dp) { state.recordRestored(restore, a2dp) })
        assertFalse(state.hasReleased(peer))
    }
}
