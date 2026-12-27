package me.kavishdevar.librepods.bluetooth

import java.util.concurrent.CountDownLatch
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestCoroutineScheduler
import me.kavishdevar.librepods.bluetooth.ControlReplayFixture.Link
import me.kavishdevar.librepods.core.bluetooth.aacp.types.ControlCommandIdentifier
import me.kavishdevar.librepods.core.data.recording.Recording
import me.kavishdevar.librepods.core.devices.ConnectionState
import me.kavishdevar.librepods.services.PhoneCallWindow
import me.kavishdevar.librepods.services.recoverWhileAttached
import org.junit.Assert.*
import org.junit.Test

class ControlRecoveryReplayTest : ControlReplayFixture() {
    @Test fun closingTheSocketCanInterruptAStuckWriter() = runBlocking {
        val clock = TestCoroutineScheduler()
        Link.clock = clock
        val peer = device("Blocked", connection = ConnectionState.DISCONNECTED, startupDispatcher = StandardTestDispatcher(clock))
        val entered = CountDownLatch(1)
        val closed = CountDownLatch(1)
        val interrupted = LinkedBlockingQueue<Boolean>()
        val output = LinkedBlockingQueue<ByteArray>()
        Link.capture = output
        try {
            assertTrue(peer.connect(peer.aacp.sessionId))
            Link.onOutput = {
                Link.onOutput = null
                entered.countDown()
                interrupted.add(closed.await(3, TimeUnit.SECONDS))
            }
            Link.onClose = { closed.countDown() }
            assertTrue(peer.aacp.requestControlUpdates(peer.aacp.sessionId))
            assertTrue(entered.await(4, TimeUnit.SECONDS))
            assertTrue(peer.linkLost(peer.aacp.linkId))
            assertEquals(true, interrupted.poll(4, TimeUnit.SECONDS))
            assertTrue(peer.connect(peer.aacp.sessionId))
            peer.aacp.queueControl(ControlCommandIdentifier.CHIME_VOLUME, byteArrayOf(42), peer.aacp.sessionId)
            assertEquals(42, output.poll(4, TimeUnit.SECONDS)?.get(7)?.toInt())
            assertTrue(output.isEmpty())
        } finally {
            closed.countDown()
            Link.onOutput = null
            Link.onClose = null
            peer.linkLost(peer.aacp.linkId)
            Link.capture = null
        }
    }

    @Test fun aRetiredStreamCannotHoldTheReplacementCommandQueue() = withQuietControls { retry ->
        val started = CountDownLatch(1)
        val release = CountDownLatch(1)
        val returned = CountDownLatch(1)
        val output = LinkedBlockingQueue<ByteArray>()
        val id = ControlCommandIdentifier.CHIME_VOLUME
        Link.capture = output
        try {
            Link.onOutput = {
                Link.onOutput = null
                started.countDown()
                // Some Bluetooth stacks can return from close before the old
                // stream returns to the caller. The new session is already live.
                release.await(7, TimeUnit.SECONDS)
                returned.countDown()
            }
            aacp.queueControl(id, byteArrayOf(92), retry.session)
            assertTrue(started.await(4, TimeUnit.SECONDS))
            assertNotNull(recoverControls(retry) { true })
            aacp.queueControl(id, byteArrayOf(21), aacp.sessionId)
            assertEquals(21, output.poll(3, TimeUnit.SECONDS)?.get(7)?.toInt())
            assertEquals(1L, returned.count)
            release.countDown()
            assertTrue(returned.await(4, TimeUnit.SECONDS))
            aacp.queueControl(id, byteArrayOf(32), aacp.sessionId)
            assertEquals(32, output.poll(3, TimeUnit.SECONDS)?.get(7)?.toInt())
            assertTrue(output.isEmpty())
        } finally {
            release.countDown()
            Link.capture = null
        }
    }

    @Test fun multipleConfirmationsOpenOneFreshControlSession() = withQuietControls { retry ->
        val old = aacp.linkId
        val previous = Link.incoming
        val opened = coroutineScope {
            List(12) { async(Dispatchers.Default) { recoverControls(retry) { true } } }.awaitAll()
        }
        assertEquals(listOf(aacp.linkId), opened.filterNotNull())
        assertNotEquals(old, aacp.linkId)
        assertNotEquals(retry.session, aacp.sessionId)
        assertNotSame(previous, Link.incoming)
        assertNull(aacp.controlRecovery.value)
        assertNull(aacp.controlUpdates.value)
        assertEquals(2, connectionNumber.value)
        assertTrue(state.value.controlStates.isEmpty())
        assertFalse(linkLost(old))
        assertNull(recoverControls(retry) { true })
        afterSensorReads(3)
        assertEquals(ConnectionState.CONNECTED, connectionState.value)
    }

    @Test fun aLateReplyWithdrawsRecoveryBeforeTheConnectionCanBeTouched() = withQuietControls { retry ->
        val owner = aacp.linkId
        afterSensorReads(3)
        assertNull(recoverControls(retry) { true })
        assertNull(aacp.controlRecovery.value)
        assertEquals(owner, aacp.linkId)
        assertEquals(1, connectionNumber.value)
    }

    @Test fun callOrActiveSensorCannotBeInterruptedByAnOldPrompt() = withQuietControls { retry ->
        assertNull(recoverControls(retry) { false })
        assertTrue(aacp.setHeartRateMonitoring(true, retry.session))
        assertNull(recoverControls(retry) { true })
        assertTrue(aacp.setHeartRateMonitoring(false, retry.session))
        startHeadTracking()
        assertNull(recoverControls(retry) { true })
        stopHeadTracking()
        assertEquals(retry.session, aacp.sessionId)
        assertNotNull(recoverControls(retry) { true })
    }

    @Test fun aRecordingThatStartedAfterThePromptKeepsItsSocket() = withQuietControls { retry ->
        val take = Recording(kotlin.uuid.Uuid.random(), java.io.File("clip.wav"), kotlin.time.Clock.System.now())
        assertTrue(aacp.startRecording(take, retry.session))
        assertNull(recoverControls(retry) { true })
        assertEquals(take, state.value.recordingState.recording)
        assertEquals(retry.session, aacp.sessionId)
    }

    @Test fun anotherAudioHostPreventsRecovery() = withQuietControls(owned = false) { retry ->
        assertFalse(state.value.owns)
        assertNull(recoverControls(retry) { true })
        assertEquals(retry.session, aacp.sessionId)
    }

    @Test fun serviceLossDuringCloseDoesNotOpenANewSocket() = withQuietControls { retry ->
        var current = true
        Link.onClose = { current = false }
        Link.onConnect = { fail("Do not reconnect after the service is gone") }
        assertNull(recoverControls(retry) { current })
        assertFalse(current)
        assertEquals(ConnectionState.DISCONNECTED, connectionState.value)
        assertNull(aacp.controlRecovery.value)
    }

    @Test fun aRefusedRecoveryLeavesTheNextManualConnectionAvailable() = withQuietControls { retry ->
        Link.onConnect = { throw java.io.IOException("Channel unavailable") }
        assertNull(recoverControls(retry) { true })
        assertEquals(ConnectionState.DISCONNECTED, connectionState.value)
        assertNull(aacp.controlRecovery.value)
        Link.onConnect = null
        assertNull(recoverControls(retry) { true })
        assertTrue(connect(aacp.sessionId))
        assertEquals(2, connectionNumber.value)
    }

    @Test fun lossOfAudioOrPairingDuringABondLookupKeepsTheSocketIntact() = withQuietControls { retry ->
        val caller = Thread.currentThread()
        var audio = false
        fun attached(): Boolean {
            assertSame(caller, Thread.currentThread())
            return audio
        }
        assertNull(recoverWhileAttached(retry, { true }, ::attached) { error("No audio") })
        audio = true
        assertNull(recoverWhileAttached(retry, { true }, ::attached) { false })
        assertNull(recoverWhileAttached(retry, { true }, ::attached) {
            assertNotSame(caller, Thread.currentThread())
            audio = false
            true
        })
        assertEquals(retry.session, aacp.sessionId)
        audio = true
        assertNotNull(recoverWhileAttached(retry, { true }, ::attached) { true })
        assertNull(recoverWhileAttached(retry, { true }, ::attached) { error("Already reopened") })
    }

    @Test fun aCallOrADelayedBondResultInvalidatesTheConfirmation() = withQuietControls { retry ->
        val calls = PhoneCallWindow()
        fun allowed(whenTapped: Long) = !calls.blocks(whenTapped)
        fun elapsed() = android.os.SystemClock.elapsedRealtime()
        assertNull(recoverWhileAttached(retry, ::allowed, { true }) {
            calls.audioMode(true, elapsed())
            calls.audioMode(false, elapsed())
            true
        })
        org.robolectric.shadows.ShadowSystemClock.advanceBy(java.time.Duration.ofMillis(1))
        assertNull(recoverWhileAttached(retry, ::allowed, { true }) {
            org.robolectric.shadows.ShadowSystemClock.advanceBy(java.time.Duration.ofSeconds(4))
            true
        })
        assertEquals(retry.session, aacp.sessionId)
        assertNotNull(recoverWhileAttached(retry, ::allowed, { true }) { true })
    }
}
