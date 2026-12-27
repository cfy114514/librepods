package me.kavishdevar.librepods.core.bluetooth.aacp.packet

import me.kavishdevar.librepods.core.data.apple.DeviceColor
import me.kavishdevar.librepods.core.devices.AirPodsModel
import org.junit.Assert.*
import org.junit.Test

class InformationPacketTest {
    private val header = byteArrayOf(4, 0, 4, 0, 0x1D, 0)
    private val fields = listOf("耳机 🎧", "A3441", "Apple Inc.", "PAIR", "1", "2", "H", "U", "L", "R", "9B12")
    private val data = fields.joinToString("\u0000\u0000").encodeToByteArray()

    @Test fun numericFirmwareSurvivesPartialReportsAndIsReplacedOnUpgrade() {
        fun report(version: String) = InformationPacket.parse(
            header + (fields.dropLast(1) + version).joinToString("\u0000").encodeToByteArray()
        )
        val eight = report("8454768").metadata
        assertEquals("8454768", eight.version3)
        assertEquals(8, eight.firmwareMajor)
        val repeat = short("Updated", eight.modelNumber).applyTo(eight)
        assertEquals(8, repeat.firmwareMajor)
        val nine = report("9442752").applyTo(repeat)
        assertEquals("9442752", nine.version3)
        assertEquals(9, nine.firmwareMajor)
        assertNull(short("Other", "A2084").applyTo(nine).firmwareMajor)
    }

    private fun short(name: String, number: String) =
        InformationPacket.parse(header + (name + "\u0000" + number).encodeToByteArray())

    @Test fun paddedAndWrappedInformationKeepsTheUnicodeNameAndWireOrder() {
        for (prefix in listOf(byteArrayOf(), byteArrayOf(2, -43, 0, 4, 0, 0), header, header + byteArrayOf(0, 4, 0))) {
            val packet = InformationPacket.parse(header + prefix + data)
            assertArrayEquals(prefix + data, packet.payload)
            val m = packet.metadata
            assertEquals(fields, listOf(m.name, m.modelNumber, m.manufacturer, m.serialNumber, m.version1,
                m.version2, m.hardwareRevision, m.updaterIdentifier, m.leftSerialNumber, m.rightSerialNumber, m.version3))
            assertEquals(AirPodsModel.AIRPODS_5_WCC, m.model)
        }
    }

    @Test fun identityIsTakenFromTheReportedModelAndNeverTheDeviceName() {
        val named = "Headset\u0000A3049\u0000A3441\u0000Apple Inc.".encodeToByteArray()
        val m = InformationPacket.parse(header + named).metadata
        assertEquals("A3049", m.name)
        assertEquals(AirPodsModel.AIRPODS_5_WCC, m.model)
        assertEquals(AirPodsModel.AIRPODS_PRO_2_USBC, short("Buds", "A3049").metadata.model)
        assertEquals(AirPodsModel.AIRPODS_MAX_2, short("Max", "A3454").metadata.model)
        val future = short("Buds", "A9999").metadata
        assertEquals(AirPodsModel.UNKNOWN, future.model)
        assertEquals("A9999", future.modelNumber)
    }

    @Test fun partialRepeatPreservesColourAndDoesNotEraseSerialsOrFirmware() {
        val first = InformationPacket.parse(header + data).metadata.copy(color = DeviceColor.Blue)
        val rename = short("Second name", "A3441")
        assertEquals(first.copy(name = "Second name"), rename.applyTo(first))
        val other = short("Second name", "A3049")
        assertEquals(other.metadata.copy(color = DeviceColor.Blue), other.applyTo(first))
        val replaced = InformationPacket.parse(header + "New\u0000A3441\u0000Apple Inc.\u0000NEW".encodeToByteArray())
        assertEquals("", replaced.applyTo(first).leftSerialNumber)
    }

    @Test fun damagedOrAmbiguousMessagesCannotReplaceTheSavedIdentity() {
        val base = header + "Name\u0000A3441".encodeToByteArray()
        for (size in 0 until base.size) {
            assertThrows(IllegalArgumentException::class.java) { InformationPacket.parse(base.copyOf(size)) }
        }
        for (body in listOf("x\u0000A123\u0000Apple Inc.", "x\u0000A1234\u0000y\u0000A5678",
            "\u0001\u0000A3441", " \u0000A3441", "Name\u0000A34411")) {
            assertThrows(IllegalArgumentException::class.java) { InformationPacket.parse(header + body.encodeToByteArray()) }
        }
        assertThrows(IllegalArgumentException::class.java) {
            InformationPacket.parse(header.copyOf().apply { this[4] = 7 } + data)
        }
        assertThrows(IllegalArgumentException::class.java) {
            InformationPacket.parse(header + byteArrayOf(-128, 0) + "A3441".encodeToByteArray())
        }
    }
}
