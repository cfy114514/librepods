package me.kavishdevar.librepods.core.bluetooth.ble

import me.kavishdevar.librepods.core.bluetooth.MacAddress
import me.kavishdevar.librepods.core.devices.Battery
import me.kavishdevar.librepods.core.devices.BatteryComponent
import me.kavishdevar.librepods.core.devices.BatterySource
import me.kavishdevar.librepods.core.devices.BatteryStatus
import org.junit.Assert.*
import org.junit.Test

class ProximityAdvertisementTest {
    private val buds = byteArrayOf(7, 25, 1) + ByteArray(24) { it.toByte() }
    private val case = byteArrayOf(7, 17, 6) + ByteArray(16) { it.toByte() }

    @Test fun truncatedOrInconsistentRecordsCannotBorrowAnAdjacentPayload() {
        for (record in listOf(buds, case)) {
            for (length in record.indices) assertNull(record.copyOf(length).proximityRecord())
            assertNull(record.clone().apply { this[1] = (this[1] - 1).toByte() }.proximityRecord())
            assertNull(record.clone().apply { this[1] = (this[1] + 1).toByte() }.proximityRecord())
        }
        assertNull(byteArrayOf(7, 0, 7, 0, 7).proximityRecord())
        assertNull((byteArrayOf(7, 1, 1, 0x42, 24) + ByteArray(24)).proximityRecord())
    }

    @Test fun recordBoundariesExcludeUnrelatedTrailersAndHonorLengthFlags() {
        for (record in listOf(buds, case)) {
            val tagged = record.clone().apply { this[1] = (this[1].toInt() or 0xE0).toByte() }
            val prefix = byteArrayOf(4, 0, 9, 1, 7)
            val trailer = byteArrayOf(8, 3, 40, 50, 60)
            assertArrayEquals(tagged, (prefix + tagged + trailer).proximityRecord())
            assertArrayEquals(record, (record + trailer).proximityRecord())
        }
    }

    @Test fun batteryMappingSkipsUnknownValuesAndKeepsDischargedCells() {
        for (raw in 0..255) {
            val sample = byteArrayOf(0, raw.toByte(), -1, -1).readBleBatteries(
                BatterySource.BUDS_ADVERT, 123L, case = 3, left = 2, right = 1
            )
            val level = raw and 0x7F
            if (level > 100) assertTrue(sample.isEmpty())
            else assertEquals(
                Battery(BatteryComponent.RIGHT, level,
                    if (raw >= 128) BatteryStatus.CHARGING else BatteryStatus.NOT_CHARGING,
                    BatterySource.BUDS_ADVERT, 123L),
                sample.single()
            )
        }
    }

    @Test fun lateBatchesCanFillMissingComponentsButDoNotRewindKnownOnes() {
        val order = BleBatteryOrder()
        val a = MacAddress("00:00:00:00:00:01")
        val b = MacAddress("00:00:00:00:00:02")
        val left = Battery(BatteryComponent.LEFT, 43, BatteryStatus.CHARGING, BatterySource.CASE_ADVERT, 50L)
        val right = left.copy(component = BatteryComponent.RIGHT, level = 30)
        val both = setOf(left, right)
        assertEquals(setOf(left), order.accept(a, 8, setOf(left)))
        assertEquals(setOf(right), order.accept(a, 7, both))
        assertTrue(order.accept(a, 7, both).isEmpty())
        assertEquals(both, order.accept(b, 6, both))
        order.forget(a)
        assertEquals(both, order.accept(a, 1, both))
        assertTrue(order.accept(b, 1, both).isEmpty())
        order.clear()
        assertEquals(both, order.accept(b, 1, both))
    }

    @Test fun newerControlChannelReadingsWinOverQueuedBluetoothUpdates() {
        val live = Battery(BatteryComponent.LEFT, 81, BatteryStatus.NOT_CHARGING, BatterySource.AACP, 100L)
        val older = live.copy(source = BatterySource.BUDS_ADVERT, level = 78, timestamp = 99L)
        val other = older.copy(component = BatteryComponent.RIGHT)
        assertEquals(setOf(live, other), setOf(live).mergeBleReadings(setOf(older, other)))
        val tied = older.copy(timestamp = 100L)
        assertEquals(setOf(live), setOf(live).mergeBleReadings(setOf(tied)))
        val unknown = live.copy(level = -1, status = BatteryStatus.UNKNOWN)
        assertEquals(setOf(older), setOf(unknown).mergeBleReadings(setOf(older)))
        val newer = older.copy(timestamp = 101L)
        assertEquals(setOf(newer), setOf(live).mergeBleReadings(setOf(newer)))
    }
}
