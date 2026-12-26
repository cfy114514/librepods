package me.kavishdevar.librepods.core.bluetooth.aacp.packet

import kotlin.random.Random
import me.kavishdevar.librepods.core.bluetooth.aacp.types.CustomEq
import me.kavishdevar.librepods.core.bluetooth.aacp.types.MessageOpcode
import me.kavishdevar.librepods.core.devices.PacketDestination
import me.kavishdevar.librepods.data.NativeEqualizer
import org.junit.Assert.*
import org.junit.Test

class CustomEqPacketTest {
    private val frame = byteArrayOf(4, 0, 4, 0, 0x63, 0, 5, 0, 1, 2, 0, 50, 100)

    @Test fun settingsUseTheCustomOpcodeAndCannotBeChangedThroughThePayload() {
        val packet = CustomEqPacket.create(CustomEq(2, 0, 50, 100))
        assertArrayEquals(frame, packet.rawPacket)
        packet.payload.fill(0)
        packet.rawPacket.fill(0)
        assertArrayEquals(frame, packet.rawPacket)
        assertEquals(PacketDestination.DEVICE, packet.destination)
        val report = CustomEqPacket.parse(frame + 0.toByte())
        assertEquals(PacketDestination.HOST, report.destination)
        assertEquals(MessageOpcode.CUSTOM_EQ, report.opcode)
        assertEquals(packet.customEq, report.customEq)
    }

    @Test fun matchesTheRustCodecAndPreviousOutgoingPathForAllBandPositions() {
        val random = Random(20261227)
        for (i in 0 until 10_100) {
            val state = if (i < 202) 1 + i / 101 else random.nextInt(-128, 128)
            val low = i % 101
            val mid = (i / 101 + low) % 101
            val high = if (i < 202) 100 - low else random.nextInt(0, 101)
            val eq = CustomEq(state, low, mid, high)
            val raw = CustomEqPacket.create(eq).rawPacket
            assertArrayEquals(NativeEqualizer.encode(state, low, mid, high, true), raw)
            val previous = AACPPacket.createUnknownPacket(MessageOpcode.CUSTOM_EQ, eq.toAACPPayload())
            assertArrayEquals(previous.rawPacket, raw)
            val decoded = NativeEqualizer.decode(raw)
            assertEquals(5, decoded.toInt() and 0xffff)
            fun field(at: Int) = (decoded ushr at).toByte().toInt()
            assertEquals(eq, CustomEq(field(16), field(24), field(32), field(40)))
            assertEquals(eq, CustomEqPacket.parse(raw).customEq)
        }
    }

    @Test fun rejectsTruncatedAndUnrelatedReportsAndBadBands() {
        for (size in frame.indices) {
            assertThrows(IllegalArgumentException::class.java) { CustomEqPacket.parse(frame.copyOf(size)) }
        }
        for (index in 0..8) {
            val invalid = frame.copyOf().apply { this[index] = (this[index].toInt() xor 1).toByte() }
            assertThrows("byte $index", IllegalArgumentException::class.java) { CustomEqPacket.parse(invalid) }
        }
        for (band in 10..12) for (outOfBounds in 101..255) {
            val invalid = frame.copyOf().apply { this[band] = outOfBounds.toByte() }
            assertThrows(IllegalArgumentException::class.java) { CustomEqPacket.parse(invalid) }
        }
    }
}
