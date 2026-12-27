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
import me.kavishdevar.librepods.core.data.apple.AccessoryState
import me.kavishdevar.librepods.core.devices.ConnectionState
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test

class AudioReconnectsTest {
    private val scope = TestScope()
    private val a = MacAddress("AA:BB:CC:DD:EE:01")
    private val b = MacAddress("AA:BB:CC:DD:EE:02")
    private val other = MacAddress("AA:BB:CC:DD:EE:03")
    private val links = AudioLinks(scope, { null }, scope.testScheduler::currentTime) { _, _ ->
        error("No live control session")
    }
    private val audio = AudioReconnects(scope, links)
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

    private val controls = mutableListOf<Boolean>()
    private var current = true

    @Test fun tileAndCardShareOneRequestAndACallCanCancelTheBinderHandoff() {
        val peer = TilePeer(a, 7, "Pair", ConnectionState.DISCONNECTED, AccessoryState.Idle)
        var call = false
        fun tile() = listeningTile(true, emptyList(), listOf(peer), cards, call)
        val action = tile() as TileAction.Reconnect
        fun wanted() = action.stillTargets(tile())
        fun fromTile() = audio.connect(
            a, action.nearby, ::wanted, submit = {
                if (!wanted()) AudioRequest.Obsolete else {
                    launches.add(a)
                    AudioRequest.Accepted
                }
            }, openControl = controls::add
        )
        fromTile()
        assertEquals(Reconnect.Pending, (tile() as TileAction.Reconnect).audio)
        call = true
        scope.runCurrent()
        assertTrue(launches.isEmpty())
        assertEquals(Reconnect.Ready, cards[a])
        call = false
        repeat(100) { fromTile(); tap(a) }
        scope.runCurrent()
        assertEquals(listOf(a), launches)
        assertTrue(controls.isEmpty())
        assertEquals(Reconnect.Pending, cards[a])
        scope.advanceTimeBy(30_000)
        scope.runCurrent()
        assertEquals(Reconnect.Failed, (tile() as TileAction.Reconnect).audio)
    }

    private fun tap(
        address: MacAddress = a,
        nearby: Boolean = false,
        reply: suspend () -> AudioRequest = { AudioRequest.Accepted }
    ) = audio.connect(
        address, nearby, { current },
        submit = { launches.add(address); reply() },
        openControl = controls::add
    )

    @Test fun eitherMissingProfileNeedsOneManualAudioRequestAlongsideControl() {
        links.seed(A2DP, listOf(a))
        links.seed(HEADSET, listOf(b))
        repeat(100) { tap(a); tap(b, nearby = true) }
        scope.runCurrent()
        assertEquals(listOf(a, b), launches)
        assertEquals(listOf(true, true), controls)
        assertTrue(cards.values.all { it == Reconnect.Ready })
    }

    @Test fun bothProfilesOrAnAlreadyConnectingSecondProfileOnlyOpenTheControls() {
        links.seed(A2DP, listOf(a, b))
        links.seed(HEADSET, listOf(a))
        links.changed(b, HEADSET, STATE_CONNECTING)
        tap(a)
        tap(b)
        scope.runCurrent()
        assertTrue(launches.isEmpty())
        assertEquals(listOf(true, true), controls)
        assertTrue(cards.values.all { it == Reconnect.Ready })
    }

    @Test fun duplicateBroadcastsFromTheCurrentRouteCannotCancelTheOtherRequest() {
        links.seed(A2DP, listOf(a))
        tap()
        repeat(100) { audio.changed(a, A2DP, STATE_CONNECTED) { fail("Duplicate must not restart discovery") } }
        assertEquals(Reconnect.Pending, cards[a])
        scope.runCurrent()
        assertEquals(listOf(a), launches)
        assertEquals(listOf(true), controls)
        assertEquals(Reconnect.Ready, cards[a])
    }

    @Test fun failureOfTheNewProfileCannotDiscardTheWorkingRouteDuringSubmission() {
        val reply = CompletableDeferred<AudioRequest>()
        links.seed(HEADSET, listOf(a))
        tap { reply.await() }
        scope.runCurrent()
        audio.changed(a, A2DP, STATE_CONNECTING)
        audio.changed(a, A2DP, STATE_DISCONNECTED)
        reply.complete(AudioRequest.Accepted)
        scope.runCurrent()
        assertEquals(Reconnect.Ready, cards[a])
        assertEquals(listOf(true), controls)
    }

    @Test fun anAssociationIsRequiredForAudioEvenWithAConnectedProfile() {
        links.seed(A2DP, listOf(other))
        tap(other)
        tap(other, nearby = true)
        current = false
        tap(a, nearby = true)
        scope.runCurrent()
        assertEquals(listOf(false), controls)
        assertTrue(launches.isEmpty())
    }

    @Test fun anExistingRouteKeepsControlsWhenTheOtherProfileIsNotAllowed() {
        links.seed(HEADSET, listOf(a, b))
        tap(a) { AudioRequest.Rejected }
        tap(b) { AudioRequest.Revoked }
        scope.runCurrent()
        assertEquals(listOf(true, true), controls)
        assertEquals(mapOf(a to Reconnect.Ready), cards)
    }

    @Test fun linkLossDuringSubmissionWaitsForAnActualConnection() {
        val reply = CompletableDeferred<AudioRequest>()
        links.seed(A2DP, listOf(a))
        tap { reply.await() }
        scope.runCurrent()
        audio.changed(a, A2DP, STATE_DISCONNECTED)
        reply.complete(AudioRequest.Accepted)
        scope.runCurrent()
        assertEquals(Reconnect.Pending, cards[a])
        assertTrue(controls.isEmpty())
        var discoveries = 0
        audio.changed(a, HEADSET, STATE_CONNECTED) { discoveries++ }
        assertEquals(1, discoveries)
        assertEquals(Reconnect.Ready, cards[a])
        // Normal profile discovery owns the control open in this case.
        assertTrue(controls.isEmpty())
    }

    @Test fun aNewProfileBroadcastOrSessionChangeBeatsALateBinderReply() {
        val reply = CompletableDeferred<AudioRequest>()
        links.seed(A2DP, listOf(a, b))
        tap(a) { withContext(NonCancellable) { reply.await() } }
        tap(b) { reply.await() }
        scope.runCurrent()
        audio.changed(a, HEADSET, STATE_CONNECTED)
        current = false
        reply.complete(AudioRequest.Accepted)
        scope.runCurrent()
        assertTrue(controls.isEmpty())
        assertTrue(cards.values.all { it == Reconnect.Ready })
    }

    @Test fun aBinderTimeoutCanRecoverControlsOnlyFromAnExistingAudioRoute() {
        val reply = CompletableDeferred<AudioRequest>()
        links.seed(HEADSET, listOf(a))
        tap(a) { reply.await() }
        tap(b) { reply.await() }
        scope.advanceTimeBy(30_000)
        scope.runCurrent()
        assertEquals(listOf(true), controls)
        assertEquals(Reconnect.Ready, cards[a])
        assertEquals(Reconnect.Failed, cards[b])
        reply.complete(AudioRequest.Accepted)
        scope.runCurrent()
        assertEquals(listOf(true), controls)
    }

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
