package me.kavishdevar.librepods.core.bluetooth.aacp

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.*
import me.kavishdevar.librepods.core.bluetooth.aacp.packet.ControlCommandPacket
import me.kavishdevar.librepods.core.bluetooth.aacp.types.ControlCommand
import me.kavishdevar.librepods.core.bluetooth.aacp.types.ControlCommandIdentifier
import me.kavishdevar.librepods.core.devices.AppleState
import me.kavishdevar.librepods.core.devices.PacketDestination
import me.kavishdevar.librepods.core.devices.withControl
import org.junit.Assert.*
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class MicrophoneModeTest {
    private val id = ControlCommandIdentifier.MIC_MODE
    private val left = MicrophoneMode.LEFT
    private val right = MicrophoneMode.RIGHT
    private val automatic = MicrophoneMode.AUTOMATIC

    private fun incoming(mode: MicrophoneMode) =
        ControlCommandPacket.parse(byteArrayOf(4, 0, 4, 0, 9, 0, 1, mode.value, 0, 0, 0))

    @Test fun onlyValidIncomingValuesReportASelectionForThisConnection() {
        val cache = AppleState(controlStates = mapOf(id to byteArrayOf(0)))
        assertNull(cache.microphoneMode(1))
        assertTrue(cache.canSelectMicrophone(1, null, right))
        for ((raw, mode) in listOf(automatic, right, left).withIndex()) {
            assertEquals(raw, mode.value.toInt())
            val packet = incoming(mode)
            assertEquals(mode.command(), packet.controlCommand)
            val state = cache.withControl(packet.controlCommand, 1, 3)
            assertEquals(mode, state.microphoneMode(1))
            assertNull(state.microphoneMode(null))
            assertNull(state.microphoneMode(2))
            assertFalse(state.canSelectMicrophone(1, mode, mode))
            assertFalse(state.canSelectMicrophone(1, null, right))
            for (next in MicrophoneMode.entries) {
                assertEquals(mode != next, state.canSelectMicrophone(1, mode, next))
                assertFalse(state.canSelectMicrophone(2, mode, next))
            }
        }
    }

    @Test fun unknownAndExtraBytesCannotReplaceTheLastValidReport() {
        val state = AppleState().withControl(left.command(), 10, 0)
        for (raw in 0..255) {
            for (bytes in listOf(byteArrayOf(raw.toByte()), byteArrayOf(raw.toByte(), 1), byteArrayOf())) {
                if (bytes.size == 1 && raw < 3) continue
                val command = ControlCommand(id, bytes)
                assertNull(MicrophoneMode.from(command))
                assertSame(state, state.withControl(command, 10, 1))
            }
        }
        assertNull(MicrophoneMode.from(ControlCommand(ControlCommandIdentifier.LISTENING_MODE, byteArrayOf(1))))
    }

    @Test fun onlyTheRequestedSettingCanFinishAndNoTapCanRetransmitIt() = runTest {
        val check = ControlUpdateCheck { currentTime }
        val query = ControlRequest.Microphone(left)
        var sent = 0
        repeat(1_000) { count ->
            assertEquals(count == 0, check.request(this, 1, query) { begin ->
                if (begin()) sent++
                true
            })
        }
        runCurrent()
        assertEquals(1, sent)
        check.report(1, ControlCommandPacket.create(left.command()))
        check.report(1, incoming(right))
        check.report(1, incoming(automatic))
        check.report(2, incoming(left))
        check.report(1, ControlCommandPacket.create(ControlCommand(id, byteArrayOf(2, 1)), PacketDestination.HOST))
        assertEquals(ControlUpdate(1, ControlUpdateStatus.WAITING, query), check.updates.value)
        assertFalse(check.request(this, 1, ControlRequest.Microphone(right)) { error("busy") })
        check.report(1, incoming(left))
        assertEquals(ControlUpdate(1, ControlUpdateStatus.RECEIVED, query), check.updates.value)
        assertFalse(check.request(this, 1, query) { error("duplicate") })
        assertTrue(check.request(this, 1, ControlRequest.Microphone(right)) { it() })
        runCurrent()
        advanceTimeBy(4_001)
        assertEquals(ControlUpdateStatus.NO_REPLY, check.updates.value?.status)
        check.report(1, incoming(right))
        assertEquals(ControlUpdateStatus.NO_REPLY, check.updates.value?.status)
        advanceTimeBy(60_000)
        assertNull(check.updates.value)
        assertEquals(1, sent)
    }

    @Test fun targetedReadNeedsARealModeAndAllowsAnEditImmediatelyAfterTheReply() = runTest {
        val check = ControlUpdateCheck { currentTime }
        val read = ControlRequest.Microphone()
        assertTrue(check.request(this, 5, read) { it() })
        runCurrent()
        check.report(5, ControlCommandPacket.parse(byteArrayOf(13, 2)))
        check.report(5, ControlCommandPacket.parse(byteArrayOf(1, 3)))
        assertEquals(ControlUpdateStatus.WAITING, check.updates.value?.status)
        check.report(5, incoming(automatic))
        assertEquals(ControlUpdateStatus.RECEIVED, check.updates.value?.status)
        assertFalse(check.request(this, 5, ControlRequest.All) { error("read cooldown") })
        assertTrue(check.request(this, 5, ControlRequest.Microphone(right)) { begin ->
            assertTrue(begin())
            check.report(5, incoming(right))
            false
        })
        runCurrent()
        assertEquals(ControlUpdateStatus.NOT_SENT, check.updates.value?.status)
    }
}
