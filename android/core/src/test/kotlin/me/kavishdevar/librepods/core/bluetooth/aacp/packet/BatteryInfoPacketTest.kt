package me.kavishdevar.librepods.core.bluetooth.aacp.packet

import me.kavishdevar.librepods.core.devices.Battery
import me.kavishdevar.librepods.core.devices.BatteryComponent
import me.kavishdevar.librepods.core.devices.BatterySource
import me.kavishdevar.librepods.core.devices.BatteryStatus
import me.kavishdevar.librepods.core.devices.isUsable
import me.kavishdevar.librepods.core.devices.mergeAacpReadings
import org.junit.Assert.*
import org.junit.Test

class BatteryInfoPacketTest {
    private fun row(id: Int, level: Int, status: Int) =
        byteArrayOf(id.toByte(), 1, level.toByte(), status.toByte(), 1)

    private fun packet(vararg rows: ByteArray) =
        rows.fold(byteArrayOf(4, 0, 4, 0, 4, 0, rows.size.toByte())) { bytes, row -> bytes + row }

    private val left = Battery(BatteryComponent.LEFT, 85, BatteryStatus.NOT_CHARGING, BatterySource.AACP, 1)
    private val right = left.copy(component = BatteryComponent.RIGHT, level = 82, source = BatterySource.BUDS_ADVERT)
    private val case = left.copy(component = BatteryComponent.CASE, level = 33, source = BatterySource.CASE_ADVERT)
    private val current = setOf(left, right, case)

    @Test fun everyUnsignedCountAndTruncationBoundaryPreservesTheNextReport() {
        val full = packet(row(2, 75, 2), row(4, 76, 2), row(8, 58, 1))
        val extended = full + row(1, 41, 2) + ByteArray(5)
        for (count in 0..255) {
            extended[6] = count.toByte()
            for (length in 0..extended.size) {
                val message = "count=$count, length=$length"
                val data = extended.copyOf(length)
                if (count in 1..4 && length >= 7 + 5 * count) {
                    val parsed = BatteryInfoPacket.parse(data)
                    assertEquals(message, count, parsed.batteries.size)
                    assertArrayEquals(message, data.copyOfRange(6, length), parsed.payload)
                } else {
                    assertThrows(message, IllegalArgumentException::class.java) { BatteryInfoPacket.parse(data) }
                }
            }
            val recovered = BatteryInfoPacket.parse(full)
            assertTrue(recovered.isCompleteReport)
            assertEquals(setOf(75, 76, 58), recovered.batteries.map { it.level }.toSet())
        }
    }

    @Test fun maxUsbCReportHasOneBatteryAndNoEarbudsOrCase() {
        // Single-row A3184 report documented in librepods-org/librepods#767.
        val frame = byteArrayOf(4, 0, 4, 0, 4, 0, 1, 1, 1, 0x64, 2, 1)
        assertTrue(BatteryInfoPacket.parse(frame).isCompleteReport)
        val reading = BatteryInfoPacket.parse(frame).batteries.single()
        assertEquals(BatteryComponent.HEADSET, reading.component)
        assertEquals(100, reading.level)
        assertEquals(BatteryStatus.NOT_CHARGING, reading.status)
        assertEquals(BatterySource.AACP, reading.source)
        for (length in frame.indices) {
            assertThrows(IllegalArgumentException::class.java) { BatteryInfoPacket.parse(frame.copyOf(length)) }
        }
    }

    @Test fun onlyUnextendedSingleHeadsetAndFullBudReportsCanAdvanceDischarge() {
        for (mask in 1..15) {
            val components = listOf(1, 2, 4, 8).filter { mask and it != 0 }
            val body = packet(*components.map { row(it, 73, 2) }.toTypedArray())
            val complete = mask == 1 || mask == 14
            assertEquals("components=$components", complete, BatteryInfoPacket.parse(body).isCompleteReport)
            assertFalse(BatteryInfoPacket.parse(body + 0.toByte()).isCompleteReport)
            body[5] = 1
            assertFalse(BatteryInfoPacket.parse(body).isCompleteReport)
        }
    }

    @Test fun documentedPro2PacketUsesComponentIdsRatherThanRowOrder() {
        val report = BatteryInfoPacket.parse(packet(row(2, 100, 2), row(4, 99, 1), row(8, 17, 2)))
        val byComponent = report.batteries.associateBy { it.component }
        assertEquals(100, byComponent.getValue(BatteryComponent.RIGHT).level)
        assertEquals(BatteryStatus.NOT_CHARGING, byComponent.getValue(BatteryComponent.RIGHT).status)
        assertEquals(99, byComponent.getValue(BatteryComponent.LEFT).level)
        assertEquals(BatteryStatus.CHARGING, byComponent.getValue(BatteryComponent.LEFT).status)
        assertEquals(17, byComponent.getValue(BatteryComponent.CASE).level)
    }

    @Test fun sentinelForOneComponentDoesNotDiscardSiblingsOrReplaceRealZero() {
        for (unknown in listOf(0x7f, 0xff)) {
            val rows = BatteryInfoPacket.parse(packet(
                row(8, unknown, 0), row(2, 0, 2), row(4, 100, 5)
            )).batteries
            val byComponent = rows.associateBy { it.component }
            assertEquals(3, rows.size)
            assertEquals(1, rows.map { it.timestamp }.distinct().size)
            assertFalse(byComponent.getValue(BatteryComponent.CASE).isUsable())
            val merged = current.mergeAacpReadings(rows, true)
            assertTrue(merged.contains(case))
            assertEquals(0, merged.single { it.component == BatteryComponent.RIGHT }.level)
            assertTrue(merged.all { it.isUsable() })
            assertEquals(BatteryStatus.OPTIMIZED_CHARGING, merged.single { it.component == BatteryComponent.LEFT }.status)
        }
    }

    @Test fun partialReportsPreserveUnmentionedReadingsOnlyWhenCaching() {
        val single = BatteryInfoPacket.parse(packet(row(2, 47, 1))).batteries
        assertEquals(setOf(left, case, single.single()), current.mergeAacpReadings(single, true))
        assertEquals(single, current.mergeAacpReadings(single, false))
        val missing = BatteryInfoPacket.parse(packet(row(2, 0xff, 2))).batteries
        assertEquals(current, current.mergeAacpReadings(missing, true))
        assertTrue(current.mergeAacpReadings(missing, false).isEmpty())
    }

    @Test fun disconnectedPlaceholderKeepsTheOriginalTimeAndSourceButNotLiveStatus() {
        for (level in listOf(0, 0xff)) {
            val absent = BatteryInfoPacket.parse(packet(row(8, level, 4))).batteries
            val result = current.mergeAacpReadings(absent, true).single { it.component == BatteryComponent.CASE }
            assertEquals(case.copy(status = BatteryStatus.DISCONNECTED), result)
            assertFalse(result.isUsable())
        }
        val resting = BatteryInfoPacket.parse(packet(row(8, 41, 4))).batteries
        assertTrue(current.mergeAacpReadings(resting, true).contains(resting.single()))
    }

    @Test fun malformedStructureAndUnsupportedValuesRemainRejected() {
        val full = packet(row(4, 85, 2), row(8, 50, 2))
        for (length in full.indices) {
            assertThrows(IllegalArgumentException::class.java) { BatteryInfoPacket.parse(full.copyOf(length)) }
        }
        for (broken in listOf(
            packet(), packet(row(5, 25, 2)), packet(row(8, 10, 3)),
            packet(row(4, 55, 1), row(4, 50, 2))
        )) {
            assertThrows(IllegalArgumentException::class.java) { BatteryInfoPacket.parse(broken) }
        }
    }

    @Test fun caseDisconnectAndRecoveryNeverCreatesAnInvalidReadingOrFreshensAnOldOne() {
        // librepods-org/librepods#1027: case 91%, 0xff disconnected, then 91% 209 ms later.
        val previous = case.copy(level = 91, timestamp = 1_000L)
        val gap = BatteryInfoPacket.parse(packet(row(8, 0xff, 4))).batteries
        val resumed = previous.copy(source = BatterySource.AACP, timestamp = 1_209L)
        for (cache in listOf(false, true)) {
            assertTrue(emptySet<Battery>().mergeAacpReadings(gap, cache).isEmpty())
            val during = setOf(previous).mergeAacpReadings(gap, cache)
            if (cache) assertEquals(previous.copy(status = BatteryStatus.DISCONNECTED), during.single())
            else assertTrue(during.isEmpty())
            assertEquals(setOf(resumed), during.mergeAacpReadings(setOf(resumed), cache))
        }
    }

    @Test fun allLevelBytesAcrossStatusesComponentsAndCacheStatesPreserveValidSiblings() {
        val parts = mapOf(1 to BatteryComponent.HEADSET, 2 to BatteryComponent.RIGHT,
            4 to BatteryComponent.LEFT, 8 to BatteryComponent.CASE)
        for ((part, component) in parts) {
            val other = if (part == 4) 2 else 4
            val old = case.copy(component = component, timestamp = 7L)
            for (status in listOf(0, 1, 2, 4, 5)) for (raw in 0..255) {
                val rows = BatteryInfoPacket.parse(packet(row(part, raw, status), row(other, 0, 2))).batteries
                val sibling = rows.single { it.component == parts.getValue(other) }
                for (cache in listOf(false, true)) {
                    val cold = emptySet<Battery>().mergeAacpReadings(rows, cache)
                    val warm = setOf(old).mergeAacpReadings(rows, cache)
                    assertTrue(cold.contains(sibling))
                    assertTrue(warm.contains(sibling))
                    assertTrue(cold.all { it.level in 0..100 })
                    assertTrue(warm.all { it.level in 0..100 })
                    if (raw <= 100) {
                        assertEquals(raw, cold.single { it.component == component }.level)
                    } else {
                        assertEquals(setOf(sibling), cold)
                        val retained = warm.singleOrNull { it.component == component }
                        val expected = when {
                            !cache -> null
                            status == 4 -> old.copy(status = BatteryStatus.DISCONNECTED)
                            else -> old
                        }
                        assertEquals(expected, retained)
                    }
                }
            }
        }
    }
}
