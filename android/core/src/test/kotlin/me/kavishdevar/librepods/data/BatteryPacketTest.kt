package me.kavishdevar.librepods.data

import me.kavishdevar.librepods.core.bluetooth.aacp.packet.BatteryInfoPacket
import me.kavishdevar.librepods.core.devices.Battery as DeviceBattery
import me.kavishdevar.librepods.core.devices.mergeAacpReadings
import org.junit.Assert.*
import org.junit.Test

class BatteryPacketTest {
    private val packet = byteArrayOf(4, 0, 4, 0, 4, 0, 3,
        4, 0, 77, 2, 0, 2, 0, 80, 2, 0, 8, 0, 42, 1, 0)

    @Test fun validReportKeepsAllLevels() {
        assertEquals(listOf(77, 80, 42), BatteryInfoPacket.parse(packet).batteries.map { it.level })
    }

    @Test fun partialFramesCannotUpdateHistory() {
        for (size in packet.indices) {
            assertThrows(IllegalArgumentException::class.java) { BatteryInfoPacket.parse(packet.copyOf(size)) }
        }
    }

    @Test fun invalidLevelIsMissingOnlyForItsOwnSide() {
        val frame = BatteryInfoPacket.parse(packet.copyOf().apply { this[9] = 101 })
        val available = emptySet<DeviceBattery>()
            .mergeAacpReadings(frame.batteries, cacheDisconnected = false)
        assertEquals(listOf(80, 42), available.map { it.level })
    }

    @Test fun rejectDuplicateSidesAndInvalidCounts() {
        for ((index, value) in listOf(12 to 4, 6 to 255)) {
            val invalid = packet.copyOf().apply { this[index] = value.toByte() }
            assertThrows(IllegalArgumentException::class.java) { BatteryInfoPacket.parse(invalid) }
        }
    }
}
