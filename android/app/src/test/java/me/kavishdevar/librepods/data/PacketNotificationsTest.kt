package me.kavishdevar.librepods.data

import java.lang.reflect.Proxy
import me.kavishdevar.librepods.bluetooth.AACPManager
import me.kavishdevar.librepods.bluetooth.ConversationAwarenessReading
import me.kavishdevar.librepods.bluetooth.EarDetectionReading
import me.kavishdevar.librepods.bluetooth.NativeAacp
import org.junit.Assert.*
import org.junit.Test

class PacketNotificationsTest {
    private fun earReading(packet: ByteArray): EarDetectionReading? {
        val frame = NativeAacp.inspectFrame(packet)
        return if (frame >= 0 && frame.toByte() == 6.toByte()) EarDetectionReading((frame ushr 8).toInt()) else null
    }

    private fun conversationLevel(packet: ByteArray): Int {
        val frame = NativeAacp.inspectFrame(packet)
        return if (frame >= 0 && frame.toByte() == 0x4b.toByte()) {
            ConversationAwarenessReading((frame ushr 8).toInt()).level
        } else -1
    }

    @Test fun batterySnapshotRemainsImmutableAcrossDuplicateReportsAndNewReadings() {
        val battery = AirPodsNotifications.BatteryNotification()
        battery.setBatteryDirect(58, true, 65, false, 42, false)
        val published = battery.getBattery()
        battery.setBatteryDirect(58, true, 65, false, 42, false)
        assertSame(published, battery.getBattery())
        assertThrows(UnsupportedOperationException::class.java) {
            (published as MutableList<Battery>)[0] = Battery(4, 0, BatteryStatus.DISCONNECTED)
        }
        battery.invalidate()
        val invalidated = battery.getBattery()
        assertEquals(listOf(58, 65, 42), invalidated.map { it.level })
        assertTrue(invalidated.all { it.status == BatteryStatus.DISCONNECTED })
        assertEquals(Battery(4, 58, BatteryStatus.CHARGING), published.first())
        battery.invalidate()
        assertSame(invalidated, battery.getBattery())
    }

    @Test fun invalidBatteryReadingsPreserveLastValidLevelAndComponentOrder() {
        val battery = AirPodsNotifications.BatteryNotification()
        battery.setBatteryDirect(58, false, 65, false, 42, false)
        val packet = byteArrayOf(4, 0, 4, 0, 4, 0, 3,
            2, 1, 127, 2, 1, 4, 1, 60, 2, 1, 8, 1, 0xFF.toByte(), 2, 1)
        battery.updateFromPacket(packet)
        assertEquals(listOf(60, 65, 42), battery.getBattery().map { it.level })
        assertEquals(BatteryStatus.DISCONNECTED, battery.getBattery()[1].status)
        assertEquals(BatteryStatus.DISCONNECTED, battery.getBattery()[2].status)
        packet[9] = 75
        packet[19] = 100
        battery.updateFromPacket(packet)
        assertEquals(listOf(60, 75, 100), battery.getBattery().map { it.level })
    }
    @Test fun packetTypesRequireTheirHeaderAndFullPayload() {
        val packets = listOf<Triple<ByteArray, Int, (ByteArray) -> Boolean>>(
            Triple(byteArrayOf(4, 0, 4, 0, 4, 0, 3) + ByteArray(15), 7) { NativeAacp.inspectFrame(it) == 0x104L },
            Triple(byteArrayOf(4, 0, 4, 0, 6, -1, 0, 1), 5) { earReading(it)?.hasStandardStatus == true },
            Triple(byteArrayOf(4, 0, 4, 0, 0x4B, 0, 2, 0, 0, 1), 8) { conversationLevel(it) >= 0 }
        )
        for ((packet, prefixLength, matches) in packets) {
            assertTrue(matches(packet))
            for (length in packet.indices) assertFalse(matches(packet.copyOf(length)))
            assertFalse(matches(packet.copyOf(packet.size + 1)))
            for (index in 0 until prefixLength) {
                val wrong = packet.copyOf()
                wrong[index] = (wrong[index].toInt() xor 0x80).toByte()
                assertFalse(matches(wrong))
            }
        }
        val control = byteArrayOf(4, 0, 4, 0, 9, 0, 0x0D, 2, 0, 0, 0)
        val frame = NativeAacp.inspectFrame(control)
        assertEquals(0x0D09L, frame and 0xffffL)
        for (length in control.indices) assertTrue(NativeAacp.inspectFrame(control.copyOf(length)) < 0)
        assertEquals(frame, NativeAacp.inspectFrame(control + 0))
    }

    @Test fun previousConnectionValuesRemainUnavailableUntilEachComponentReportsAgain() {
        val battery = AirPodsNotifications.BatteryNotification()
        battery.setBatteryDirect(58, true, 65, true, 42, true)
        battery.invalidate()
        assertEquals(listOf(58, 65, 42), battery.getBattery().map { it.level })
        assertTrue(battery.getBattery().all { it.status == BatteryStatus.DISCONNECTED })
        val packet = byteArrayOf(4, 0, 4, 0, 4, 0, 3,
            4, 1, 60, 2, 1, 2, 1, 127, 2, 1, 8, 1, 127, 2, 1)
        battery.updateFromPacket(packet)
        assertEquals(BatteryStatus.NOT_CHARGING, battery.getBattery()[0].status)
        assertEquals(BatteryStatus.DISCONNECTED, battery.getBattery()[1].status)
        assertEquals(BatteryStatus.DISCONNECTED, battery.getBattery()[2].status)
    }

    @Test fun historyReceivesExactWireReadingsWhileLiveStateKeepsTheLastValidLevel() {
        val battery = AirPodsNotifications.BatteryNotification()
        val data = byteArrayOf(4, 0, 4, 0, 4, 0, 3,
            4, 1, 69, 5, 1, -1, 1, 82, -1, 1, 4, 1, -1, 1, 1)
        val received = battery.updateFromPacket(data)
        for (size in listOf(21, 23)) assertTrue(battery.updateFromPacket(data.copyOf(size)).isEmpty())
        assertEquals(Battery(4, 69, BatteryStatus.DISCONNECTED), battery.getBattery().first())
        data[5] = -1
        data[9] = 76
        assertEquals(Battery(4, 76, 5), battery.updateFromPacket(data).first())
        assertEquals(listOf(Battery(4, 69, 5), Battery(255, 82, 255), Battery(4, 255, 1)), received)
        val stored = BatteryHistorySnapshot().merge("11:22:33:44:55:66", received, 50)
        assertEquals(mapOf(4 to BatteryHistoryReading(69, 50)), stored.readings)
    }

    @Test fun ancNameTracksChangesAndShortEventsPreserveState() {
        val anc = AirPodsNotifications.ANC()
        anc.updateStatus(2)
        assertEquals("ON", anc.name)
        anc.updateStatus(3)
        assertEquals("TRANSPARENCY", anc.name)
        anc.updateStatus(-1)
        assertEquals(-1, anc.status)
        val ear = AirPodsNotifications.EarDetection()
        assertNull(earReading(byteArrayOf()))
        assertEquals(listOf<Byte>(1, 1), ear.status)
    }

    @Test fun extendedEarFramesKeepBroadcastPositionsAndMediaPolicyTail() {
        val notification = AirPodsNotifications.EarDetection()
        val standard = byteArrayOf(4, 0, 4, 0, 6, -1, 0, 1)
        val standardReading = checkNotNull(earReading(standard))
        assertTrue(standardReading.hasStandardStatus)
        assertEquals(1, standardReading.wornCount)
        notification.updateStatus(standardReading)
        assertEquals(listOf<Byte>(0, 1), notification.status)

        val extended = standard.copyOf().apply { this[6] = -1; this[7] = -2 } + byteArrayOf(0, 0)
        val reading = checkNotNull(earReading(extended))
        assertFalse(reading.hasStandardStatus)
        assertArrayEquals(byteArrayOf(-1, -2), byteArrayOf(reading.left, reading.right))
        assertEquals(2, reading.wornCount)
        notification.updateStatus(reading)
        assertEquals(listOf<Byte>(0, 1), notification.status)

        val overlapping = checkNotNull(earReading(standard + 0))
        assertFalse(overlapping.hasStandardStatus)
        assertEquals(0.toByte(), overlapping.left)
        assertEquals(1.toByte(), overlapping.right)
        assertEquals(1, overlapping.wornCount)
    }

    @Test fun earPlaybackPlansPreserveTheReportAndEveryWearTransition() {
        val expected = listOf(
            listOf(2, 10, 10),
            listOf(5, 0, 8),
            listOf(5, 4, 0)
        )
        for (size in listOf(8, 9, 13, 14, 129)) for (worn in 0..2) {
            val frame = ByteArray(size) { -1 }
            byteArrayOf(4, 0, 4, 0, 6, 0, -42, -43).copyInto(frame)
            frame[size - 2] = if (worn > 0) 0 else 17
            frame[size - 1] = if (worn == 2) 0 else 19
            val packed = NativeAacp.inspectFrame(frame) ushr 8
            val reported = (frame[6].toInt() and 255) or ((frame[7].toInt() and 255) shl 8)
            val low = reported or (worn shl 16) or (if (size == 8) (1 shl 18) else 0)
            assertEquals(low.toLong(), packed and 0x7FFFF)
            val reading = EarDetectionReading(packed.toInt())
            for (prior in 0..2) {
                val plan = reading.playbackPlan(prior)
                val flags = (if (plan.restore) 1 else 0) + (if (plan.forcePause) 2 else 0) +
                    (if (plan.play) 4 else 0) + (if (plan.pause) 8 else 0)
                assertEquals(expected[worn][prior], flags)
            }
        }
        assertEquals(NativeAacp.TRUNCATED_PAYLOAD, NativeAacp.inspectFrame(byteArrayOf(4, 0, 4, 0, 6, 0, 0)))
    }

    @Test fun conversationDeliversUnsignedLevelsAndMarksMalformedFrames() {
        val manager = AACPManager()
        val received = mutableListOf<Pair<Int, Boolean?>>()
        val callback = AACPManager.PacketCallback::class.java
        manager.setPacketCallback(Proxy.newProxyInstance(callback.classLoader, arrayOf(callback)) { _, method, args ->
            if (method.name.startsWith("onConversationAwarenessReceived")) {
                val report = ConversationAwarenessReading(args!![0] as Int)
                received += report.level to report.desiredSpeaking
            }
            null
        } as AACPManager.PacketCallback)
        val frame = byteArrayOf(4, 0, 4, 0, 0x4b, 0, 2, 0, -99, 0)
        for (level in 0..255) {
            frame[9] = level.toByte()
            assertEquals(level, conversationLevel(frame))
            manager.receivePacket(frame)
        }
        assertEquals(NativeAacp.TRUNCATED_PAYLOAD, NativeAacp.inspectFrame(frame.copyOf(9)))
        for (invalid in listOf(frame.copyOf(11), frame.copyOf().apply { this[5] = 1 },
            frame.copyOf().apply { this[6] = 3 }, frame.copyOf().apply { this[7] = 1 })) {
            assertEquals(-1, conversationLevel(invalid))
            val callbacks = received.size
            manager.receivePacket(invalid)
            assertEquals(-1 to null, received.removeAt(callbacks))
        }
        manager.receivePacket(frame, manager.captureDeviceSession()) { false }
        val expected = (0..255).map { level -> level to when (level) {
            1, 2 -> true
            3, 6, 8, 9 -> false
            else -> null
        } }
        assertEquals(expected, received)
    }

    @Test fun deviceOffReplyOverridesStalePreferenceInEitherDirection() {
        assertFalse(isOffListeningModeAllowed(byteArrayOf(2), true))
        assertTrue(isOffListeningModeAllowed(byteArrayOf(1), false))
        assertFalse(isOffListeningModeAllowed(null, false))
        assertTrue(isOffListeningModeAllowed(byteArrayOf(), true))
    }
}
