package me.kavishdevar.librepods.bluetooth

import java.util.concurrent.LinkedBlockingQueue
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestCoroutineScheduler
import me.kavishdevar.librepods.bluetooth.ControlReplayFixture.Link
import me.kavishdevar.librepods.core.bluetooth.aacp.types.ControlCommandIdentifier
import me.kavishdevar.librepods.core.data.RawGestures
import me.kavishdevar.librepods.core.data.StemAction
import me.kavishdevar.librepods.core.devices.ConnectionState
import me.kavishdevar.librepods.shortcuts.observeGestureReporting
import org.junit.Assert.*
import org.junit.Test

class StemConfigurationReplayTest : ControlReplayFixture() {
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
}
