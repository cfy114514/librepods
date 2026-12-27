package me.kavishdevar.librepods.bluetooth

import android.app.Application
import android.bluetooth.BluetoothSocket
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestCoroutineScheduler
import kotlinx.coroutines.withTimeout
import me.kavishdevar.librepods.core.bluetooth.aacp.ControlRecovery
import me.kavishdevar.librepods.core.bluetooth.aacp.ControlUpdateStatus
import me.kavishdevar.librepods.core.bluetooth.aacp.ListeningChange
import me.kavishdevar.librepods.core.bluetooth.aacp.MicrophoneMode
import me.kavishdevar.librepods.core.bluetooth.aacp.microphoneMode
import me.kavishdevar.librepods.core.bluetooth.aacp.packet.CustomEqPacket
import me.kavishdevar.librepods.core.bluetooth.aacp.packet.RTBuddyPacket
import me.kavishdevar.librepods.core.bluetooth.aacp.types.ControlCommandIdentifier
import me.kavishdevar.librepods.core.bluetooth.aacp.types.CustomEq
import me.kavishdevar.librepods.core.bluetooth.aacp.types.SensorDataWxBuddyPayload
import me.kavishdevar.librepods.core.data.recording.Recording
import me.kavishdevar.librepods.core.data.RawGestures
import me.kavishdevar.librepods.core.data.StemAction
import me.kavishdevar.librepods.core.devices.AppleDevice
import me.kavishdevar.librepods.core.devices.BatteryComponent
import me.kavishdevar.librepods.core.devices.BatteryStatus
import me.kavishdevar.librepods.core.devices.ConnectionState
import me.kavishdevar.librepods.presentation.AccessoryScreenTest
import me.kavishdevar.librepods.presentation.screens.apple.ControlsTestRunner
import me.kavishdevar.librepods.services.PhoneCallWindow
import me.kavishdevar.librepods.services.recoverWhileAttached
import me.kavishdevar.librepods.shortcuts.observeGestureReporting
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.annotation.RealObject
import java.io.InputStream
import java.io.OutputStream
import java.util.concurrent.CountDownLatch
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

@RunWith(ControlsTestRunner::class)
@Config(sdk = [33, 37], application = Application::class, shadows = [ControlHandshakeReplayTest.Link::class])
class ControlHandshakeReplayTest : AccessoryScreenTest() {
    @Implements(BluetoothSocket::class)
    class Link {
        companion object {
            lateinit var clock: TestCoroutineScheduler
            val requests = mutableListOf<Pair<Long, Int>>()
            var partial = false
            lateinit var incoming: LinkedBlockingQueue<ByteArray>
            @Volatile var onOutput: (() -> Unit)? = null
            @Volatile var onClose: (() -> Unit)? = null
            @Volatile var onConnect: (() -> Unit)? = null
            @Volatile var capture: LinkedBlockingQueue<ByteArray>? = null
        }

        @RealObject private lateinit var socket: BluetoothSocket
        private var passes = 0
        @Volatile private var open = false
        private val frames = LinkedBlockingQueue<ByteArray>()
        private val source = object : InputStream() {
            override fun read(): Int = error("Expected a packet read")
            override fun read(bytes: ByteArray, offset: Int, count: Int): Int {
                val frame = frames.take()
                if (frame.isEmpty()) return -1
                frame.copyInto(bytes, offset)
                return frame.size
            }
        }
        private val sink = object : OutputStream() {
            override fun write(b: Int) = error("Expected a packet write")
            override fun write(bytes: ByteArray, offset: Int, count: Int) {
                val opcode = bytes[offset + 4].toInt()
                requests.add(clock.currentTime to opcode)
                capture?.add(bytes.copyOfRange(offset, offset + count))
                if (opcode == 0x29) {
                    passes++
                    val info = listOf("Buds", "A3063", "Apple Inc.", "PAIR", "1", "2", "H", "U", "L", "R", "9A348")
                    frames.add(byteArrayOf(4, 0, 4, 0, 29, 0) + info.joinToString("\u0000").encodeToByteArray())
                    frames.add(byteArrayOf(4, 0, 4, 0, 9, 0, 1, 2))
                    if (partial) frames.add(byteArrayOf(4, 0, 4, 0, 4, 0, 3))
                    frames.add(byteArrayOf(
                        4, 0, 4, 0, 4, 0, 3, 4, 1, (72 - passes).toByte(), 2, 1, 2, 1, 65, 2, 1, 8, 1, 59, 2, 1
                    ))
                }
            }
        }
        @Implementation fun connect() {
            onConnect?.invoke()
            incoming = frames
            open = true
        }
        @Implementation fun isConnected(): Boolean = open
        @Implementation fun getInputStream(): InputStream = source
        @Implementation fun getOutputStream(): OutputStream {
            onOutput?.invoke()
            return sink
        }
        @Implementation fun close() {
            // Android can take the socket's own monitor to start closing it.
            synchronized(socket) {
                open = false
                onClose?.invoke()
                frames.offer(byteArrayOf())
            }
        }
    }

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

    @Test fun gestureSettingsWaitForTheFirstValidReportOnEveryConnection() = runBlocking {
        val clock = TestCoroutineScheduler()
        Link.clock = clock
        val peer = device("Stems", connection = ConnectionState.DISCONNECTED, startupDispatcher = StandardTestDispatcher(clock))
        val controls = peer.aacp
        val output = LinkedBlockingQueue<ByteArray>()
        val hold = RawGestures(long = true)
        val id = ControlCommandIdentifier.RAW_GESTURES_CONFIG
        Link.capture = output
        try {
            repeat(3) {
                assertTrue(peer.connect(controls.sessionId))
                val session = controls.sessionId
                assertFalse(controls.sendRawGesturesConfig(hold, session) { true })
                assertTrue(output.isEmpty())
                peer.afterSensorReads(2)
                assertTrue(controls.sendRawGesturesConfig(hold, session) { true })
                assertArrayEquals(byteArrayOf(4, 0, 4, 0, 9, 0, id.value, 8, 0, 0, 0), output.remove())
                assertNull(peer.state.value.controlStates[id])
                assertTrue(peer.linkLost(controls.linkId))
                assertFalse(controls.sendRawGesturesConfig(hold, session) { true })
            }
        } finally {
            peer.linkLost(controls.linkId)
            Link.capture = null
        }
    }

    @Test fun aCallThatStartedDuringAStreamWaitCancelsGestureCapture() = withQuietControls { retry ->
        val output = LinkedBlockingQueue<ByteArray>()
        var permitted = true
        Link.capture = output
        try {
            Link.onOutput = { permitted = false }
            assertFalse(aacp.sendRawGesturesConfig(RawGestures(long = true), retry.session) { permitted })
            assertTrue(output.isEmpty())
        } finally {
            Link.onOutput = null
            Link.capture = null
        }
    }

    @Test fun aFreshResponseRestoresOnlyTheLastGestureChoiceOnce() = runBlocking {
        val clock = TestCoroutineScheduler()
        Link.clock = clock
        val peer = device("Hold", connection = ConnectionState.DISCONNECTED, startupDispatcher = StandardTestDispatcher(clock))
        val controls = peer.aacp
        val output = LinkedBlockingQueue<ByteArray>()
        val calls = MutableStateFlow(false)
        val scheduler = TestCoroutineScheduler()
        val observer = launch(StandardTestDispatcher(scheduler)) {
            observeGestureReporting(peer, MutableStateFlow(true), MutableStateFlow(null), calls) { true }
        }
        fun expect(mask: Byte) {
            scheduler.runCurrent()
            val id = ControlCommandIdentifier.RAW_GESTURES_CONFIG
            assertArrayEquals(byteArrayOf(4, 0, 4, 0, 9, 0, id.value, mask, 0, 0, 0), output.poll())
            assertTrue(output.isEmpty())
        }
        Link.capture = output
        try {
            repeat(2) {
                assertTrue(peer.connect(controls.sessionId))
                scheduler.runCurrent()
                assertNull(controls.respondingSession.value)
                peer.updateSettings { it.copy(rightLongPressAction = StemAction.VOLUME_DOWN) }
                scheduler.runCurrent()
                assertTrue(output.isEmpty())
                peer.afterSensorReads(2)
                assertEquals(controls.sessionId, controls.respondingSession.value)
                expect(8)
                repeat(12) { i -> peer.afterSensorReads(3 - i % 2) }
                scheduler.runCurrent()
                assertTrue(output.isEmpty())
                calls.value = true
                expect(0)
                calls.value = false
                expect(8)
                assertTrue(peer.linkLost(controls.linkId))
                assertNull(controls.respondingSession.value)
            }
        } finally {
            observer.cancel()
            scheduler.runCurrent()
            peer.linkLost(controls.linkId)
            Link.capture = null
        }
    }

    private fun withQuietControls(
        owned: Boolean = true, block: suspend AppleDevice.(ControlRecovery) -> Unit
    ) = runBlocking {
        val clock = TestCoroutineScheduler()
        Link.clock = clock
        val peer = device("Quiet", connection = ConnectionState.DISCONNECTED, startupDispatcher = StandardTestDispatcher(clock))
        val controls = peer.aacp
        try {
            assertTrue(peer.connect(controls.sessionId))
            if (!owned) Link.incoming.add(byteArrayOf(4, 0, 4, 0, 9, 0, 6, 0, 0, 0, 0))
            peer.afterSensorReads(2)
            Link.onOutput = {
                Link.onOutput = null
                throw java.io.IOException("No output stream")
            }
            assertTrue(controls.requestControlUpdates(controls.sessionId))
            val retry = withTimeout(4_000) { controls.controlRecovery.first { it != null }!! }
            peer.block(retry)
        } finally {
            Link.onOutput = null
            Link.onClose = null
            Link.onConnect = null
            peer.linkLost(controls.linkId)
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

    @Test fun ownershipLossSurvivesBurstsButCannotCrossAPhysicalReconnect() = runBlocking {
        val clock = TestCoroutineScheduler()
        Link.clock = clock
        val peer = device("Replay", connection = ConnectionState.DISCONNECTED, startupDispatcher = StandardTestDispatcher(clock))
        fun report(value: Byte) {
            Link.incoming.add(byteArrayOf(4, 0, 4, 0, 9, 0, 6, value, 0, 0, 0))
        }
        repeat(3) {
            assertTrue(peer.connect(peer.aacp.sessionId))
            try {
                assertNull(peer.state.value.ownership)
                report(0)
                val first = withTimeout(5_000) { peer.state.first { !it.owns } }
                assertEquals(peer.aacp.sessionId, first.ownership?.session)
                assertNull(first.ownership?.lostAt)
                report(1)
                repeat(20) { report(0) }
                val lost = withTimeout(5_000) { peer.state.first { it.ownership?.lostAt != null } }
                assertFalse(lost.owns)
            } finally {
                assertTrue(peer.linkLost(peer.aacp.linkId))
            }
            assertNull(peer.state.value.ownership)
        }
    }

    private fun heartReport(bpm: Int): ByteArray {
        val sample = ByteArray(18).apply { this[1] = bpm.toByte() }
        val command = byteArrayOf(8, 19, 26, 18) + sample
        val data = byteArrayOf(58, command.size.toByte()) + command
        return byteArrayOf(4, 0, 4, 0, 23, 0, 0, 0, 16, 0, data.size.toByte(), 0) + data
    }

    // An ordinary control report queues behind the sensor bytes on the same
    // socket, so no wall-clock sleep is needed to assert the final reading.
    private suspend fun AppleDevice.afterSensorReads(marker: Int): Int? {
        Link.incoming.add(byteArrayOf(4, 0, 4, 0, 9, 0, 13, marker.toByte()))
        val last = withTimeout(5_000) {
            state.first { it.controlStates[ControlCommandIdentifier.LISTENING_MODE]?.firstOrNull()?.toInt() == marker }
        }
        return last.currentHeartRate?.bpm
    }

    private fun withHeartStream(block: suspend AppleDevice.() -> Unit) = runBlocking {
        val clock = TestCoroutineScheduler()
        Link.clock = clock
        val peer = device("HR", connection = ConnectionState.DISCONNECTED, startupDispatcher = StandardTestDispatcher(clock))
        try {
            assertTrue(peer.connect(peer.aacp.sessionId))
            assertTrue(peer.aacp.setHeartRateMonitoring(true, peer.aacp.sessionId))
            peer.block()
        } finally {
            peer.linkLost(peer.aacp.linkId)
        }
    }

    @Test fun oneSensorReportSurvivesEverySocketReadBoundary() = withHeartStream {
        Link.incoming.add(heartReport(99))
        assertEquals(99, afterSensorReads(2))
        for (cut in 1 until heartReport(75).size) {
            val report = heartReport(cut + 60)
            Link.incoming.add(report.copyOf(cut))
            Link.incoming.add(report.copyOfRange(cut, report.size))
            assertEquals("split at $cut", cut + 60, afterSensorReads(2 + cut % 2))
        }
    }

    @Test fun coalescedReportsKeepTheLastValueAndDoNotSwallowTheNextControl() = withHeartStream {
        Link.incoming.add(heartReport(78) + heartReport(85))
        assertEquals(85, afterSensorReads(3))
        assertNotNull(state.value.currentHeartRate?.receivedElapsedMillis)
        Link.incoming.add(heartReport(95).copyOf(13))
        assertEquals(85, afterSensorReads(2))
        Link.incoming.add(heartReport(86))
        assertEquals(86, afterSensorReads(3))
    }

    @Test fun aLongSensorRecordCanEndBesideAnOrdinaryControlOnTheLastRead() = withHeartStream {
        // SensorDataWX field 3 contains 2,048 bytes before the command.
        val sample = heartReport(83)
        val body = byteArrayOf(26, -128, 16) + ByteArray(2_048) + sample.copyOfRange(12, sample.size)
        val control = byteArrayOf(4, 0, 4, 0, 9, 0, 31, 52)
        val stream = sample.copyOf(10) + byteArrayOf(body.size.toByte(), (body.size ushr 8).toByte()) + body + control
        for (start in stream.indices step 1_024) {
            Link.incoming.add(stream.copyOfRange(start, minOf(start + 1_024, stream.size)))
        }
        assertEquals(83, afterSensorReads(2))
        assertEquals(52, state.value.controlStates[ControlCommandIdentifier.CHIME_VOLUME]?.first()?.toInt())
    }

    @Test fun aBadProtobufDoesNotDiscardTheFollowingReadingInTheSameRead() = withHeartStream {
        val invalid = byteArrayOf(4, 0, 4, 0, 23, 0, 0, 0, 16, 0, 1, 0, -1)
        Link.incoming.add(heartReport(75) + invalid + heartReport(82))
        assertEquals(82, afterSensorReads(2))
    }

    @Test fun replacingThePhysicalSocketDiscardsAnIncompleteSensorMessage() = withHeartStream {
        val old = heartReport(141)
        Link.incoming.add(heartReport(74) + old.copyOf(13))
        withTimeout(5_000) { state.first { it.currentHeartRate?.bpm == 74 } }
        assertTrue(linkLost(aacp.linkId))
        assertTrue(connect(aacp.sessionId))
        assertTrue(aacp.setHeartRateMonitoring(true, aacp.sessionId))
        Link.incoming.add(old.copyOfRange(13, old.size))
        assertNull(afterSensorReads(2))
        Link.incoming.add(heartReport(82))
        assertEquals(82, afterSensorReads(3))
    }

    @Test fun packedFirmwareSelectsTheSensorServiceAndGatesEqOnTheWire() = runBlocking {
        val clock = TestCoroutineScheduler()
        Link.clock = clock
        val peer = device("Buds", connection = ConnectionState.DISCONNECTED, startupDispatcher = StandardTestDispatcher(clock))
        val controls = peer.aacp
        val output = LinkedBlockingQueue<ByteArray>()
        fun next() = requireNotNull(output.poll(5, TimeUnit.SECONDS))
        fun service() = (RTBuddyPacket.parse(next()).rtBuddyPayload as SensorDataWxBuddyPayload)
            .data.serviceSettings.serviceValue
        suspend fun identify(version: String) {
            val info = listOf("Buds", "A3063", "Apple Inc.", "PAIR", "1", "2", "H", "U", "L", "R", version)
            Link.incoming.add(byteArrayOf(4, 0, 4, 0, 29, 0) + info.joinToString("\u0000").encodeToByteArray())
            withTimeout(5_000) { peer.metadata.first { it.version3 == version } }
        }
        Link.capture = output
        try {
            assertTrue(peer.connect(controls.sessionId))
            val owner = controls.sessionId
            identify("8454800") // 8B41
            assertTrue(controls.setHeartRateMonitoring(true, owner))
            assertEquals(19, service())
            peer.setCustomEqEnabled(true, owner)
            // A permitted write on the same queue is a barrier for the rejected EQ edit.
            controls.queueControl(ControlCommandIdentifier.CHIME_VOLUME, byteArrayOf(50), owner)
            assertEquals(9, next()[4].toInt())
            identify("9442752") // 9A348
            assertTrue(controls.setHeartRateMonitoring(false, owner))
            assertEquals(19, service()) // Unsubscribe from the original service.
            assertTrue(controls.setHeartRateMonitoring(true, owner))
            assertEquals(84, service())
            peer.setCustomEqEnabled(true, owner)
            assertTrue(CustomEqPacket.parse(next()).customEq.isEnabled())
            assertTrue(controls.setHeartRateMonitoring(false, owner))
            assertEquals(84, service())
            assertTrue(output.isEmpty())
        } finally {
            peer.linkLost(controls.linkId)
            Link.capture = null
        }
    }

    @Test fun controlRefreshCannotStartWhenTheStreamOnlyOpensAfterTheDeadline() =
        blockedRequest(microphone = false)

    @Test fun microphoneWriteCannotStartWhenTheStreamOnlyOpensAfterTheDeadline() =
        blockedRequest(microphone = true)

    private fun blockedRequest(microphone: Boolean) = runBlocking {
        val clock = TestCoroutineScheduler()
        Link.clock = clock
        val peer = device("Busy", connection = ConnectionState.DISCONNECTED, startupDispatcher = StandardTestDispatcher(clock))
        val controls = peer.aacp
        val output = LinkedBlockingQueue<ByteArray>()
        val entered = CountDownLatch(1)
        Link.capture = output
        try {
            assertTrue(peer.connect(controls.sessionId))
            val owner = controls.sessionId
            Link.onOutput = {
                Link.onOutput = null
                org.robolectric.shadows.ShadowSystemClock.advanceBy(java.time.Duration.ofSeconds(5))
                entered.countDown()
            }
            if (microphone) {
                assertTrue(controls.requestMicrophone(owner, null, MicrophoneMode.LEFT))
            } else {
                assertTrue(controls.requestControlUpdates(owner))
            }
            assertTrue(entered.await(4, TimeUnit.SECONDS))
            // Wait for the same writer lock with an independent valid command.
            val id = ControlCommandIdentifier.CHIME_VOLUME
            controls.queueControl(id, byteArrayOf(44), owner)
            assertArrayEquals(byteArrayOf(4, 0, 4, 0, 9, 0, id.value, 44, 0, 0, 0),
                output.poll(4, TimeUnit.SECONDS))
            withTimeout(4_000) { controls.controlUpdates.first { it?.status == ControlUpdateStatus.NOT_SENT } }
            assertTrue(output.isEmpty())
        } finally {
            Link.onOutput = null
            peer.linkLost(controls.linkId)
            Link.capture = null
        }
    }

    @Test fun aNewerTapAndElapsedDeadlineBothWinAtTheSocket() = runBlocking {
        val clock = TestCoroutineScheduler()
        Link.clock = clock
        val peer = device("Delayed", connection = ConnectionState.DISCONNECTED, startupDispatcher = StandardTestDispatcher(clock))
        val output = LinkedBlockingQueue<ByteArray>()
        val id = ControlCommandIdentifier.LISTENING_MODE
        val controls = peer.aacp
        val entered = CountDownLatch(1)
        val release = CountDownLatch(1)
        Link.capture = output
        try {
            assertTrue(peer.connect(controls.sessionId))
            val owner = controls.sessionId
            peer.afterSensorReads(2)
            Link.onOutput = {
                entered.countDown()
                check(release.await(4, TimeUnit.SECONDS))
            }
            controls.queueControl(id, byteArrayOf(3), owner)
            assertTrue(entered.await(4, TimeUnit.SECONDS))
            assertEquals(ListeningChange(owner, 3, true), controls.listeningChange.value)
            controls.queueControl(id, byteArrayOf(4), owner)
            Link.onOutput = null
            release.countDown()
            assertEquals(4, output.poll(4, TimeUnit.SECONDS)?.get(7)?.toInt())
            assertEquals(ListeningChange(owner, 4, true), controls.listeningChange.value)
            peer.afterSensorReads(3)
            assertEquals(ListeningChange(owner, 4, true), controls.listeningChange.value)
            peer.afterSensorReads(4)
            withTimeout(4_000) { controls.listeningChange.first { it == null } }

            Link.onOutput = {
                Link.onOutput = null
                org.robolectric.shadows.ShadowSystemClock.advanceBy(java.time.Duration.ofSeconds(5))
            }
            controls.queueControl(id, byteArrayOf(2), owner)
            withTimeout(4_000) { controls.listeningChange.first { it?.waiting == false } }
            assertTrue(output.isEmpty())
            assertEquals(4, peer.state.value.controlStates[id]?.single()?.toInt())

            // A deliberate retry is allowed. Disconnect retires its status and the old callback.
            controls.queueControl(id, byteArrayOf(2), owner)
            assertEquals(2, output.poll(4, TimeUnit.SECONDS)?.get(7)?.toInt())
            assertTrue(peer.linkLost(controls.linkId))
            assertNull(controls.listeningChange.value)
            assertTrue(peer.connect(controls.sessionId))
            controls.queueControl(id, byteArrayOf(3), owner)
            assertNull(controls.listeningChange.value)
            assertTrue(output.isEmpty())
        } finally {
            release.countDown()
            Link.onOutput = null
            peer.linkLost(controls.linkId)
            Link.capture = null
        }
    }

    private fun withEqualizer(block: suspend AppleDevice.(LinkedBlockingQueue<ByteArray>) -> Unit) = runBlocking {
        val clock = TestCoroutineScheduler()
        Link.clock = clock
        val peer = device("EQ", connection = ConnectionState.DISCONNECTED, startupDispatcher = StandardTestDispatcher(clock))
        val output = LinkedBlockingQueue<ByteArray>()
        Link.capture = output
        try {
            assertTrue(peer.connect(peer.aacp.sessionId))
            peer.reportEq(CustomEq(2, 34, 78, 56), 2)
            peer.block(output)
        } finally {
            Link.onOutput = null
            peer.linkLost(peer.aacp.linkId)
            Link.capture = null
        }
    }

    private suspend fun AppleDevice.reportEq(curve: CustomEq, marker: Int) {
        Link.incoming.add(CustomEqPacket.create(curve).rawPacket)
        afterSensorReads(marker)
        assertEquals(curve, state.value.customEq)
        assertNull(state.value.requestedEq)
    }

    @Test fun aReconnectDoesNotCarryAnOldEqOrWriteBandsOverAnUnknownCurve() = withEqualizer { output ->
        assertTrue(linkLost(aacp.linkId))
        assertTrue(connect(aacp.sessionId))
        assertNull(state.value.customEq)
        assertNull(state.value.requestedEq)
        setCustomEq(90, 91, 92, aacp.sessionId)
        aacp.queueControl(ControlCommandIdentifier.LISTENING_MODE, byteArrayOf(3))
        assertEquals(9, output.poll(4, TimeUnit.SECONDS)?.get(4)?.toInt())
        assertTrue(output.isEmpty())
    }

    @Test fun aCurveSentLocallyIsNotAReportFromTheHeadphones() = withEqualizer { output ->
        val reported = state.value.customEq
        setCustomEq(33, 44, 55, aacp.sessionId)
        aacp.queueControl(ControlCommandIdentifier.LISTENING_MODE, byteArrayOf(3))
        assertEquals(CustomEq(2, 33, 44, 55), CustomEqPacket.parse(output.poll(4, TimeUnit.SECONDS)!!).customEq)
        assertEquals(9, output.poll(4, TimeUnit.SECONDS)?.get(4)?.toInt())
        assertEquals(reported, state.value.customEq)
        assertEquals(CustomEq(2, 33, 44, 55), state.value.requestedEq)
        reportEq(CustomEq(2, 33, 44, 55), 3)
    }

    @Test fun anUnknownEqModeCannotReplaceTheEditableCurve() = withEqualizer {
        val saved = state.value.customEq
        Link.incoming.add(CustomEqPacket.create(CustomEq(9, 88, 77, 66)).rawPacket)
        afterSensorReads(3)
        assertEquals(saved, state.value.customEq)
    }

    @Test fun expiredEqualizerCannotWriteAfterTheEditorRestoresItsBaseline() = withEqualizer { output ->
        Link.onOutput = {
            Link.onOutput = null
            org.robolectric.shadows.ShadowSystemClock.advanceBy(java.time.Duration.ofSeconds(1))
            aacp.queueControl(ControlCommandIdentifier.LISTENING_MODE, byteArrayOf(3))
        }
        setCustomEq(23, 76, 32, aacp.sessionId)
        assertEquals(9, output.poll(4, TimeUnit.SECONDS)?.get(4)?.toInt())
        assertNull(state.value.requestedEq)
    }

    @Test fun anIncomingEqDuringAStreamWaitPreventsTheStaleCurve() = withEqualizer { output ->
        val newer = CustomEq(1, 99, 77, 55)
        Link.onOutput = {
            Link.onOutput = null
            runBlocking { reportEq(newer, 3) }
        }
        setCustomEq(28, 78, 56, aacp.sessionId)
        aacp.queueControl(ControlCommandIdentifier.LISTENING_MODE, byteArrayOf(4))
        assertEquals(9, output.poll(4, TimeUnit.SECONDS)?.get(4)?.toInt())
        assertEquals(newer, state.value.customEq)
        assertTrue(output.isEmpty())
    }

    @Test fun aCancelledChoiceCannotCrossAStreamWait() = runBlocking {
        val clock = TestCoroutineScheduler()
        Link.clock = clock
        val peer = device("Cancelled", connection = ConnectionState.DISCONNECTED, startupDispatcher = StandardTestDispatcher(clock))
        val output = LinkedBlockingQueue<ByteArray>()
        val controls = peer.aacp
        Link.capture = output
        try {
            assertTrue(peer.connect(controls.sessionId))
            peer.afterSensorReads(2)
            var valid = true
            Link.onOutput = { valid = false }
            assertFalse(controls.selectListeningMode(3, controls.sessionId, cycleFrom = 2) { valid })
            assertTrue(output.isEmpty())

            // The user changed mode on the stem while this tile was waiting for output.
            Link.onOutput = { runBlocking { peer.afterSensorReads(3) } }
            assertFalse(controls.selectListeningMode(4, controls.sessionId, cycleFrom = 2))
            assertTrue(output.isEmpty())
        } finally {
            Link.onOutput = null
            peer.linkLost(controls.linkId)
            Link.capture = null
        }
    }

    @Test fun aBlockedToneWriteYieldsToTheLatestSlide() = delayedLevel(renew = true)
    @Test fun aBlockedToneWriteDoesNotSurpriseAfterRollback() = delayedLevel(renew = false)

    private fun delayedLevel(renew: Boolean) = runBlocking {
        val clock = TestCoroutineScheduler()
        Link.clock = clock
        val peer = device("Delayed level", connection = ConnectionState.DISCONNECTED, startupDispatcher = StandardTestDispatcher(clock))
        val output = LinkedBlockingQueue<ByteArray>()
        val controls = peer.aacp
        val tone = ControlCommandIdentifier.CHIME_VOLUME
        val mode = ControlCommandIdentifier.LISTENING_MODE
        Link.capture = output
        try {
            assertTrue(peer.connect(controls.sessionId))
            val owner = controls.sessionId
            peer.afterSensorReads(2)
            Link.onOutput = {
                Link.onOutput = null
                if (renew) controls.queueControl(tone, byteArrayOf(18, 80), owner)
                else org.robolectric.shadows.ShadowSystemClock.advanceBy(java.time.Duration.ofSeconds(1))
                controls.queueControl(mode, byteArrayOf(3), owner)
            }
            controls.queueControl(tone, byteArrayOf(90, 80), owner)
            if (renew) {
                assertArrayEquals(byteArrayOf(4, 0, 4, 0, 9, 0, tone.value, 18, 80, 0, 0),
                    output.poll(4, TimeUnit.SECONDS))
            }
            assertArrayEquals(byteArrayOf(4, 0, 4, 0, 9, 0, mode.value, 3, 0, 0, 0),
                output.poll(4, TimeUnit.SECONDS))
            assertTrue(output.isEmpty())
        } finally {
            Link.onOutput = null
            peer.linkLost(controls.linkId)
            Link.capture = null
        }
    }

    @Test fun sendingLevelsDoesNotForgeAccessoryReports() = runBlocking {
        val clock = TestCoroutineScheduler()
        Link.clock = clock
        val peer = device("Levels", connection = ConnectionState.DISCONNECTED, startupDispatcher = StandardTestDispatcher(clock))
        val output = LinkedBlockingQueue<ByteArray>()
        val controls = peer.aacp
        val volume = ControlCommandIdentifier.CHIME_VOLUME
        val adaptive = ControlCommandIdentifier.AUTO_ANC_STRENGTH
        fun report(id: ControlCommandIdentifier, level: Byte) =
            Link.incoming.add(byteArrayOf(4, 0, 4, 0, 9, 0, id.value, level, 0, 0, 0))
        fun level(id: ControlCommandIdentifier) = peer.state.value.controlStates[id]?.firstOrNull()?.toInt()
        Link.capture = output
        try {
            assertTrue(peer.connect(controls.sessionId))
            report(volume, 62)
            report(adaptive, 31)
            peer.afterSensorReads(4)
            val owner = controls.sessionId
            controls.queueControl(volume, byteArrayOf(84, 80), owner)
            controls.queueControl(adaptive, byteArrayOf(55), owner)
            // A later command on the same writer ensures both flushes have finished.
            controls.queueControl(ControlCommandIdentifier.LISTENING_MODE, byteArrayOf(2), owner)
            for (id in listOf(volume, adaptive, ControlCommandIdentifier.LISTENING_MODE)) {
                assertEquals(id.value, output.poll(4, TimeUnit.SECONDS)?.get(6))
            }
            assertEquals(62, level(volume))
            assertEquals(31, level(adaptive))
            report(volume, -1)
            report(adaptive, 108)
            peer.afterSensorReads(2)
            assertEquals(62, level(volume))
            assertEquals(31, level(adaptive))
            report(volume, 84)
            report(adaptive, 0)
            peer.afterSensorReads(4)
            assertEquals(84, level(volume))
            assertEquals(0, level(adaptive))
        } finally {
            peer.linkLost(controls.linkId)
            Link.capture = null
        }
    }

    @Test fun writingAModeNeverReplacesTheLastHeadphoneReport() = runBlocking {
        val clock = TestCoroutineScheduler()
        Link.clock = clock
        val peer = device("Quiet", connection = ConnectionState.DISCONNECTED, startupDispatcher = StandardTestDispatcher(clock))
        val output = LinkedBlockingQueue<ByteArray>()
        val id = ControlCommandIdentifier.LISTENING_MODE
        fun mode() = peer.state.value.controlStates[id]?.singleOrNull()?.toInt()
        Link.capture = output
        try {
            assertTrue(peer.connect(peer.aacp.sessionId))
            val session = peer.aacp.sessionId
            peer.afterSensorReads(2)
            assertTrue(peer.aacp.selectListeningMode(3, session, cycleFrom = 2))
            assertArrayEquals(byteArrayOf(4, 0, 4, 0, 9, 0, 13, 3, 0, 0, 0), output.poll(1, TimeUnit.SECONDS))
            assertEquals("The accessory has not confirmed transparency", 2, mode())
            // An old tile assuming the choice already took effect must not advance it again.
            assertFalse(peer.aacp.selectListeningMode(4, session, cycleFrom = 3))
            assertTrue(output.isEmpty())
            peer.afterSensorReads(3)
            assertEquals(3, mode())
            assertTrue(peer.linkLost(peer.aacp.linkId))
            assertNull(mode())
            assertTrue(peer.connect(peer.aacp.sessionId))
            assertFalse(peer.aacp.selectListeningMode(2, session))
            assertNull(mode())
        } finally {
            peer.linkLost(peer.aacp.linkId)
            Link.capture = null
        }
    }

    @Test fun malformedModeCannotReplaceAReportOrCompleteAControlCheck() = runBlocking {
        val clock = TestCoroutineScheduler()
        Link.clock = clock
        val peer = device("Replay", connection = ConnectionState.DISCONNECTED, startupDispatcher = StandardTestDispatcher(clock))
        val output = LinkedBlockingQueue<ByteArray>()
        Link.capture = output
        try {
            assertTrue(peer.connect(peer.aacp.sessionId))
            peer.afterSensorReads(3)
            assertTrue(peer.aacp.requestControlUpdates(peer.aacp.sessionId))
            assertEquals(15, output.poll(5, TimeUnit.SECONDS)?.get(4)?.toInt())
            Link.incoming.add(byteArrayOf(4, 0, 4, 0, 9, 0, 13, 0, 0, 0, 0))
            Link.incoming.add(byteArrayOf(4, 0, 4, 0, 9, 0, 13, 5, 0, 0, 0))
            Link.incoming.add(byteArrayOf(4, 0, 4, 0, 9, 0, 13, 2, 4, 0, 0))
            Link.incoming.add(byteArrayOf(4, 0, 4, 0, 4, 0, 1, 4, 1, 79, 2, 1))
            withTimeout(5_000) { peer.state.first { state -> state.battery.any { it.level == 79 } } }
            assertArrayEquals(byteArrayOf(3), peer.state.value.controlStates[ControlCommandIdentifier.LISTENING_MODE])
            assertEquals(ControlUpdateStatus.WAITING, peer.aacp.controlUpdates.value?.status)
            peer.afterSensorReads(2)
            withTimeout(5_000) { peer.aacp.controlUpdates.first { it?.status == ControlUpdateStatus.RECEIVED } }
            assertEquals(2, peer.state.value.controlStates[ControlCommandIdentifier.LISTENING_MODE]?.single()?.toInt())
        } finally {
            peer.linkLost(peer.aacp.linkId)
            Link.capture = null
        }
    }

    @Test fun microphoneChangesRequireAReportOnTheSameControlSocket() = runBlocking {
        val clock = TestCoroutineScheduler()
        Link.clock = clock
        val peer = device("Mic", connection = ConnectionState.DISCONNECTED, startupDispatcher = StandardTestDispatcher(clock))
        val controls = peer.aacp
        val output = LinkedBlockingQueue<ByteArray>()
        val auto = MicrophoneMode.AUTOMATIC
        val right = MicrophoneMode.RIGHT
        val left = MicrophoneMode.LEFT
        fun report(value: Byte) {
            Link.incoming.add(byteArrayOf(4, 0, 4, 0, 9, 0, 1, value, 0, 0, 0))
        }
        suspend fun received() = withTimeout(5_000) {
            controls.controlUpdates.first { it?.status == ControlUpdateStatus.RECEIVED }
        }
        Link.capture = output
        try {
            assertTrue(peer.connect(controls.sessionId))
            val owner = controls.sessionId
            assertTrue(output.isEmpty())
            assertTrue(controls.requestMicrophone(owner, null, null))
            assertArrayEquals(byteArrayOf(4, 0, 4, 0, 15, 0, -1, -1, -1, -1), output.poll(5, TimeUnit.SECONDS))
            report(99)
            Link.incoming.add(byteArrayOf(4, 0, 4, 0, 9, 0, 13, 2))
            withTimeout(5_000) { peer.state.first { ControlCommandIdentifier.LISTENING_MODE in it.controlStates } }
            assertNull(peer.state.value.microphoneMode(owner))
            assertEquals(ControlUpdateStatus.WAITING, controls.controlUpdates.value?.status)
            report(0)
            received()
            assertEquals(auto, peer.state.value.microphoneMode(owner))
            assertFalse(controls.requestMicrophone(owner, auto, auto))
            assertFalse(controls.requestMicrophone(owner, right, left))
            assertTrue(controls.requestMicrophone(owner, auto, left))
            repeat(50) { assertFalse(controls.requestMicrophone(owner, auto, left)) }
            assertArrayEquals(byteArrayOf(4, 0, 4, 0, 9, 0, 1, 2, 0, 0, 0), output.poll(5, TimeUnit.SECONDS))
            assertEquals(auto, peer.state.value.microphoneMode(owner))
            report(1)
            withTimeout(5_000) { peer.state.first { it.microphoneMode(owner) == right } }
            assertEquals(ControlUpdateStatus.WAITING, controls.controlUpdates.value?.status)
            report(2)
            received()
            assertEquals(left, peer.state.value.microphoneMode(owner))
            assertTrue(peer.linkLost(controls.linkId))
            assertNull(controls.controlUpdates.value)
            assertNull(peer.state.value.microphoneMode(owner))
            assertTrue(peer.connect(controls.sessionId))
            assertFalse(controls.requestMicrophone(owner, left, right))
            assertNull(peer.state.value.microphoneMode(controls.sessionId))
            assertTrue(output.isEmpty())
            // A bad mode must not count as a successful general refresh either.
            assertTrue(controls.requestControlUpdates(controls.sessionId))
            assertEquals(15, output.poll(5, TimeUnit.SECONDS)?.get(4)?.toInt())
            report(3)
            Link.incoming.add(byteArrayOf(4, 0, 4, 0, 4, 0, 1, 4, 1, 72, 2, 1))
            withTimeout(5_000) { peer.state.first { state -> state.battery.any { it.level == 72 } } }
            assertEquals(ControlUpdateStatus.WAITING, controls.controlUpdates.value?.status)
            report(1)
            received()
            assertEquals(right, peer.state.value.microphoneMode(controls.sessionId))
        } finally {
            peer.linkLost(controls.linkId)
            Link.capture = null
        }
    }

    @Test fun learnTwiceSkipOnceRetryMalformed() = runBlocking {
        val clock = TestCoroutineScheduler()
        Link.clock = clock
        val peer = device("Replay", connection = ConnectionState.DISCONNECTED, startupDispatcher = StandardTestDispatcher(clock))
        val wanted = listOf(1, 0x4d, 0x0f, 0x29, 0x30)
        val counts = mutableListOf<Int>()
        suspend fun awaitRead(pass: Int) {
            withTimeout(5_000) {
                peer.state.first { state ->
                    state.battery.size == 3 && state.battery.any {
                        it.component == BatteryComponent.LEFT && it.level == 72 - pass &&
                            it.status == BatteryStatus.NOT_CHARGING
                    }
                }
            }
        }

        // The reader runs on real IO. Only the sender's clock advances virtually.
        for (index in 0..3) {
            Link.partial = index == 3
            Link.requests.clear()
            val start = clock.currentTime
            assertTrue(peer.connect(peer.aacp.sessionId))
            clock.advanceTimeBy(801)
            awaitRead(1)
            clock.advanceTimeBy(3_800)
            if (index != 2) awaitRead(2)
            clock.advanceUntilIdle()
            val first = wanted.mapIndexed { i, code -> start + i * 200L to code }
            val retry = first.map { (t, code) -> t + 3_800 to code }
            assertEquals(if (index == 2) first else first + retry, Link.requests)
            assertEquals("9A348", peer.metadata.value.version3)
            counts.add(Link.requests.size)
            assertTrue(peer.linkLost(peer.aacp.linkId))
        }
        assertEquals(listOf(10, 10, 5, 10), counts)
    }

    @Test fun retirementStopsEveryRemainingInitializationStep() = runBlocking {
        val clock = TestCoroutineScheduler()
        Link.clock = clock
        Link.partial = false
        val peer = device("Replay", connection = ConnectionState.DISCONNECTED, startupDispatcher = StandardTestDispatcher(clock))
        for (cutoff in listOf(0L, 1L, 199L, 201L, 401L, 601L, 801L, 3_799L, 3_801L, 4_201L)) {
            Link.requests.clear()
            assertTrue(peer.connect(peer.aacp.sessionId))
            clock.advanceTimeBy(cutoff)
            val before = Link.requests.toList()
            val steps = listOf(0L, 200L, 400L, 600L, 800L, 3_800L, 4_000L, 4_200L, 4_400L, 4_600L)
            assertEquals("cutoff=$cutoff", steps.count { it < cutoff }, before.size)
            assertTrue(peer.linkLost(peer.aacp.linkId))
            clock.advanceUntilIdle()
            assertEquals("cutoff=$cutoff", before, Link.requests)
        }
    }
}
