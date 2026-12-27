package me.kavishdevar.librepods.core.bluetooth.aacp

import me.kavishdevar.librepods.core.utils.PostureHint
import me.kavishdevar.librepods.core.data.apple.BuddyState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.cancel
import me.kavishdevar.librepods.QueuedTestDispatcher
import me.kavishdevar.librepods.bluetooth.RtBuddyHeadTracking
import me.kavishdevar.librepods.core.bluetooth.aacp.packet.RTBuddyPacket
import me.kavishdevar.librepods.core.bluetooth.aacp.types.SensorDataWxBuddyPayload
import me.kavishdevar.librepods.core.devices.AirPodsModel
import me.kavishdevar.librepods.core.devices.AppleMetadata
import me.kavishdevar.librepods.core.bluetooth.aacp.rtbuddy.proto.SensorServiceType
import me.kavishdevar.librepods.core.utils.HeadTracking
import org.junit.Assert.*
import org.junit.Test
import kotlin.time.Duration.Companion.milliseconds

class MotionStreamTest {
    private val metadata = AppleMetadata(model = AirPodsModel.AIRPODS_5_WCC)
    private var now = 0L
    private val stream = MotionStream { now }
    private val dispatcher = QueuedTestDispatcher()
    private val scope = CoroutineScope(dispatcher)
    private val commands = mutableListOf<Pair<Int, Long>>()

    @Test fun packedFirmwareUsesTheSameInitialMotionServiceAsNamedFirmware() {
        for ((version, expected) in listOf(
            "6619472" to SensorServiceType.ACTIVITY, "6F21" to SensorServiceType.ACTIVITY,
            "8454800" to SensorServiceType.DEVMOTION6, "8B41" to SensorServiceType.DEVMOTION6
        )) {
            val info = AppleMetadata(model = AirPodsModel.AIRPODS_PRO_1, version3 = version)
            val fresh = MotionStream { now }
            fresh.subscribe(MotionConsumer.PREVIEW, true, info, 40.milliseconds)
            assertEquals(version, expected.number, fresh.current?.service)
        }
    }

    private fun request(who: MotionConsumer, enabled: Boolean) {
        stream.subscribe(who, enabled, metadata, 40.milliseconds)
        dispatcher.drain()
    }

    @Test fun serviceCanChangeDuringDiscoveryAndLastClientStopsTheCorrectStream() {
        stream.start(scope, { id, interval -> commands.add(id to interval.inWholeMilliseconds) }, { fail() })
        request(MotionConsumer.PREVIEW, true)
        stream.discover(15)
        dispatcher.drain()
        assertEquals(listOf(79 to 40L, 79 to 0L, 15 to 40L), commands)
        assertTrue(stream.accepts(15))
        assertFalse(stream.accepts(16))
        request(MotionConsumer.CALL, true)
        request(MotionConsumer.PREVIEW, false)
        assertEquals(3, commands.size)
        request(MotionConsumer.CALL, false)
        assertEquals(15 to 0L, commands.last())
        assertFalse(stream.accepts(15))
        scope.cancel()
        dispatcher.drain()
    }

    @Test fun failureCanOnlyEndItsOwnRequest() {
        var failed: MotionStream.Request? = null
        stream.start(scope, { _, _ -> false }, { failed = it })
        request(MotionConsumer.CALL, true)
        val old = requireNotNull(failed)
        request(MotionConsumer.CALL, false)
        request(MotionConsumer.CALL, true)
        assertFalse(stream.releaseIfStalled(old))
        assertTrue(stream.releaseIfStalled(requireNotNull(failed)))
        assertFalse(stream.active)
        scope.cancel()
        dispatcher.drain()
    }

    @Test fun aCallKeepsItsSubscriptionButCannotReactivateThePausedScreen() {
        request(MotionConsumer.PREVIEW, true)
        assertEquals(BuddyState.WAITING, stream.previewState)
        stream.received()
        assertEquals(BuddyState.ACTIVE, stream.previewState)
        request(MotionConsumer.CALL, true)
        val call = stream.current
        request(MotionConsumer.PREVIEW, false)
        assertTrue(stream.active)
        assertEquals(BuddyState.INACTIVE, stream.previewState)
        stream.updatePreviewInterval(80.milliseconds)
        stream.received()
        assertSame(call, stream.current)
        assertEquals(BuddyState.INACTIVE, stream.previewState)
        request(MotionConsumer.CALL, false)
        stream.updatePreviewInterval(10.milliseconds)
        assertFalse(stream.active)
    }

    @Test fun timeoutAfterStartupRechecksRecentSamplesAndDoesNotRetireNewRequests() {
        request(MotionConsumer.PREVIEW, true)
        val old = requireNotNull(stream.current)
        stream.received()
        now = 4_999
        assertFalse(stream.releaseIfStalled(old))
        now = 5_000
        stream.received() // The packet won the lock before the timeout callback.
        assertFalse(stream.releaseIfStalled(old))
        stream.updatePreviewInterval(80.milliseconds)
        assertEquals(BuddyState.WAITING, stream.previewState)
        now = 10_000
        assertFalse(stream.releaseIfStalled(old))
        val updated = requireNotNull(stream.current)
        stream.received()
        now += 5_000
        assertTrue(stream.releaseIfStalled(updated))
        assertFalse(stream.active)
        assertEquals(BuddyState.INACTIVE, stream.previewState)
        assertFalse(stream.accepts(updated.service))
    }

    @Test fun phoneOnlyMotionCannotCalibratePostureAndDroppedPacketsBreakContinuity() {
        val payload = ByteArray(9 + 49).apply {
            this[9] = 3
            this[9 + 36] = 4
        }
        val tracker = HeadTracking()
        assertTrue(tracker.updateFromPayload(payload, threshold = null))
        assertNotNull(tracker.motionReport.value)
        assertEquals(PostureHint.WAITING, tracker.posture.hint.value)
        assertTrue(tracker.updateFromPayload(payload, threshold = 20))
        assertEquals(PostureHint.CALIBRATE, tracker.posture.hint.value)
        assertTrue(tracker.posture.calibrateUpright())
        payload[10] = 0x80.toByte()
        assertFalse(tracker.updateFromPayload(payload))
        assertEquals(PostureHint.WAITING, tracker.posture.hint.value)
        assertFalse(tracker.posture.calibrateUpright())
    }

    @Test fun useOnlyCompleteMotionDescriptors() {
        val properties = byteArrayOf(16, 0, 0, 9) + "AccessoryService".toByteArray() +
            byteArrayOf(10, 0, 0, 9) + "devmotion6".toByteArray()
        val descriptor = byteArrayOf(8, 15, 0x12, properties.size.toByte()) + properties
        val message = byteArrayOf(0x2a, descriptor.size.toByte()) + descriptor
        val frame = byteArrayOf(4, 0, 4, 0, 0x17, 0, 0, 0, 0x10, 0, message.size.toByte(), 0) + message
        assertEquals(15, RtBuddyHeadTracking.discover(frame))
        assertNull(RtBuddyHeadTracking.discover(frame.copyOf(frame.size - 1)))
        assertNull(RtBuddyHeadTracking.discover(frame.apply { this[lastIndex] = 0 }))
    }

    @Test fun decodeCapturedA3441MotionAndKeepDeviceCalibrationLocal() {
        // Same A3441 USB frame as the fork's RtBuddyHeadTrackingTest, with sequence 127.
        val frame = "040004001700000010004400087f10013a3e080f1a3a0180ed935e120100000300831f7607460000000073aec0427cfa92004c00feffab8400e5730ee4ff210019004302f202620114e8843ca1020000".hexToByteArray()
        val decoded = (RTBuddyPacket.parse(frame).rtBuddyPayload as SensorDataWxBuddyPayload).data
        assertEquals(15, decoded.command.serviceValue)
        val data = decoded.command.payload.toByteArray()
        val first = HeadTracking()
        val second = HeadTracking()
        assertTrue(first.updateFromPayload(data))
        assertNotNull(first.motionReport.value)
        assertNotNull(first.referenceQuaternion.value)
        assertNull(second.motionReport.value)
        assertNull(second.referenceQuaternion.value)
        assertFalse(second.updateFromPayload(data.copyOf(12)))
        first.reset()
        assertNull(first.motionReport.value)
        assertNull(first.referenceQuaternion.value)
        assertArrayEquals(floatArrayOf(0f, 0f, 0f, 1f), first.headQuaternion.value, 0f)
    }
}
