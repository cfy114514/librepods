package me.kavishdevar.librepods.core.bluetooth.aacp

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import me.kavishdevar.librepods.core.bluetooth.aacp.packet.ControlCommandPacket
import me.kavishdevar.librepods.core.bluetooth.aacp.types.ControlCommand
import me.kavishdevar.librepods.core.bluetooth.aacp.types.ControlCommandIdentifier
import me.kavishdevar.librepods.core.devices.PacketDestination
import org.junit.Assert.*
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ControlUpdateCheckTest {
    private val command = ControlCommand(ControlCommandIdentifier.LISTENING_MODE_CONFIGS, byteArrayOf(6))
    private val incoming = ControlCommandPacket.create(command, PacketDestination.HOST)
    private val other = ControlCommandPacket.parse(byteArrayOf(4, 0, 4, 0, 9, 0, 13, 2, 0, 0, 0))

    @Test fun repeatedTapsSendOnceAndNeitherCachedNorOutboundDataCounts() = runTest {
        val check = ControlUpdateCheck { currentTime }
        var sent = 0
        repeat(1_000) { index ->
            assertEquals(index == 0, check.request(this, 6, ControlRequest.All) { begin ->
                if (begin()) sent++
                true
            })
        }
        check.report(6, incoming)
        runCurrent()
        assertEquals(1, sent)
        check.report(6, ControlCommandPacket.create(command))
        check.report(5, incoming)
        assertEquals(ControlUpdate(6, ControlUpdateStatus.WAITING), check.updates.value)
        check.report(6, other)
        assertEquals(ControlUpdate(6, ControlUpdateStatus.RECEIVED), check.updates.value)
        advanceTimeBy(7_999)
        assertFalse(check.request(this, 6, ControlRequest.HoldModes) { error("duplicate") })
        advanceTimeBy(1)
        runCurrent()
        assertNull(check.updates.value)
        assertEquals(1, sent)
    }

    @Test fun aTargetedRequestNeedsTheSingleByteListEvenWhenOtherReportsArrive() = runTest {
        val check = ControlUpdateCheck { currentTime }
        check.request(this, 19, ControlRequest.HoldModes) { begin -> begin() }
        runCurrent()
        val bad = command.copy(value = byteArrayOf(7, 4))
        check.report(19, ControlCommandPacket.create(bad, PacketDestination.HOST))
        check.report(19, other)
        assertEquals(ControlUpdateStatus.WAITING, check.updates.value?.status)
        advanceTimeBy(3_999)
        check.report(19, ControlCommandPacket.create(command.copy(value = byteArrayOf(0)), PacketDestination.HOST))
        assertEquals(ControlUpdateStatus.RECEIVED, check.updates.value?.status)
    }

    @Test fun theDeadlineAlsoAppliesWhenTheTimerIsLateAndThereIsNoRetry() = runTest {
        var elapsed = 0L
        val check = ControlUpdateCheck { elapsed }
        var writes = 0
        check.request(this, 9, ControlRequest.HoldModes) { begin -> writes++; begin() }
        runCurrent()
        elapsed = 4_000
        check.report(9, incoming)
        advanceTimeBy(4_000)
        runCurrent()
        assertEquals(ControlUpdateStatus.NO_REPLY, check.updates.value?.status)
        check.report(9, incoming)
        assertEquals(ControlUpdateStatus.NO_REPLY, check.updates.value?.status)
        advanceTimeBy(60_000)
        assertEquals(1, writes)
        assertNull(check.updates.value)
    }

    @Test fun responseDuringFlushOnlyCountsAfterASuccessfulSend() = runTest {
        for (success in listOf(true, false)) {
            val check = ControlUpdateCheck { currentTime }
            check.request(this, 7, ControlRequest.HoldModes) { begin ->
                assertTrue(begin())
                assertFalse(begin())
                check.report(7, incoming)
                assertEquals(ControlUpdateStatus.WAITING, check.updates.value?.status)
                success
            }
            runCurrent()
            assertEquals(if (success) ControlUpdateStatus.RECEIVED else ControlUpdateStatus.NOT_SENT,
                check.updates.value?.status)
        }
    }

    @Test fun timeoutBeforeTheWriterRunsSkipsTheDeviceAndExceptionsStayLocal() = runTest {
        var elapsed = 0L
        val check = ControlUpdateCheck { elapsed }
        var writes = 0
        check.request(this, 7, ControlRequest.All) { begin ->
            if (begin()) writes++
            true
        }
        elapsed = 4_000
        runCurrent()
        assertEquals(ControlUpdateStatus.NOT_SENT, check.updates.value?.status)
        assertEquals(0, writes)
        check.clear()
        check.request(this, 8, ControlRequest.HoldModes) { throw java.io.IOException() }
        runCurrent()
        assertEquals(ControlUpdateStatus.NOT_SENT, check.updates.value?.status)
    }

    @Test fun disconnectedRequestsAndStaleCallbacksCannotAffectTheNextConnection() = runTest {
        val check = ControlUpdateCheck { currentTime }
        assertFalse(check.request(CoroutineScope(Job().apply { cancel() }), 1, ControlRequest.HoldModes) { error("closed") })
        check.request(this, 2, ControlRequest.All) { begin ->
            assertTrue(begin())
            check.clear()
            assertNull(check.updates.value)
            check.request(this@runTest, 3, ControlRequest.All) { it() }
            false
        }
        runCurrent()
        check.report(2, incoming)
        assertEquals(ControlUpdate(3, ControlUpdateStatus.WAITING), check.updates.value)
        advanceTimeBy(3_000)
        check.clear()
        check.request(this, 4, ControlRequest.All) { it() }
        runCurrent()
        advanceTimeBy(3_000)
        assertEquals(ControlUpdate(4, ControlUpdateStatus.WAITING), check.updates.value)
        check.report(4, incoming)
        advanceTimeBy(3_000)
        assertEquals(ControlUpdate(4, ControlUpdateStatus.RECEIVED), check.updates.value)
    }
}
