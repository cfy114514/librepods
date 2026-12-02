package me.kavishdevar.librepods.data

import me.kavishdevar.librepods.bluetooth.NativeAacp
import org.junit.Assert.*
import org.junit.Test

class PacketNotificationsTest {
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
            Triple(byteArrayOf(4, 0, 4, 0, 6, -1, 0, 1), 5) { NativeAacp.readEarDetection(it).hasStandardStatus },
            Triple(byteArrayOf(4, 0, 4, 0, 0x4B, 0, 2, 0, 0, 1), 8) { NativeAacp.decodeConversationAwareness(it) >= 0 }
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
        ear.updateStatus(NativeAacp.readEarDetection(byteArrayOf()))
        assertEquals(listOf<Byte>(1, 1), ear.status)
        val conversation = AirPodsNotifications.ConversationalAwarenessNotification()
        conversation.updateFromPacket(byteArrayOf())
        assertEquals(0.toByte(), conversation.status)
    }

    @Test fun extendedEarFramesKeepBroadcastPositionsAndMediaPolicyTail() {
        val notification = AirPodsNotifications.EarDetection()
        val standard = byteArrayOf(4, 0, 4, 0, 6, -1, 0, 1)
        val standardReading = NativeAacp.readEarDetection(standard)
        assertTrue(standardReading.hasStandardStatus)
        assertEquals(1, standardReading.wornCount)
        notification.updateStatus(standardReading)
        assertEquals(listOf<Byte>(0, 1), notification.status)

        val extended = standard.copyOf().apply { this[6] = -1; this[7] = -2 } + byteArrayOf(0, 0)
        val reading = NativeAacp.readEarDetection(extended)
        assertTrue(reading.isValid)
        assertFalse(reading.hasStandardStatus)
        assertArrayEquals(byteArrayOf(-1, -2), byteArrayOf(reading.left, reading.right))
        assertEquals(2, reading.wornCount)
        notification.updateStatus(reading)
        assertEquals(listOf<Byte>(0, 1), notification.status)
    }

    @Test fun conversationLevelIsUnsignedAndOnlyValidFramesUpdateState() {
        val notification = AirPodsNotifications.ConversationalAwarenessNotification()
        val valid = byteArrayOf(4, 0, 4, 0, 0x4b, 0, 2, 0, -99, -1)
        assertEquals(255, notification.updateFromPacket(valid))
        assertEquals((-1).toByte(), notification.status)
        for (invalid in listOf(valid.copyOf(9), valid.copyOf(11),
            valid.copyOf().apply { this[6] = 3 })) {
            assertEquals(-1, notification.updateFromPacket(invalid))
            assertEquals((-1).toByte(), notification.status)
        }
        assertEquals(0, notification.updateFromPacket(valid.copyOf().apply { this[9] = 0 }))
        assertEquals(0.toByte(), notification.status)
    }

    @Test fun deviceOffReplyOverridesStalePreferenceInEitherDirection() {
        assertFalse(isOffListeningModeAllowed(byteArrayOf(2), true))
        assertTrue(isOffListeningModeAllowed(byteArrayOf(1), false))
        assertFalse(isOffListeningModeAllowed(null, false))
        assertTrue(isOffListeningModeAllowed(byteArrayOf(), true))
    }
}
