package me.kavishdevar.librepods.core.bluetooth.aacp.packet

import org.junit.Assert.*
import org.junit.Test

class RenamePacketTest {
    @Test fun encodesTheLittleEndianUtf8LengthBeforeTheName() {
        val name = "工作 🎧"
        val bytes = name.encodeToByteArray()
        val packet = RenamePacket.create(name)
        assertArrayEquals(byteArrayOf(4, 0, 4, 0, 0x1a, 0, 1, 11, 0) + bytes, packet.rawPacket)
        assertArrayEquals(packet.rawPacket.copyOfRange(6, packet.rawPacket.size), packet.payload)
    }

    @Test fun enforcesTheWireLimitAndRejectsInvalidInput() {
        val exact = "听".repeat(85)
        assertNull(renameProblem(exact))
        assertEquals(255 + 9, RenamePacket.create(exact).rawPacket.size)
        assertEquals(RenameProblem.TOO_LONG, renameProblem(exact + "a"))
        assertEquals(RenameProblem.INVALID, renameProblem("a\u0000b"))
        assertEquals(RenameProblem.INVALID, renameProblem("\uD800"))
        assertEquals(RenameProblem.EMPTY, renameProblem("   "))
        assertThrows(IllegalArgumentException::class.java) { RenamePacket.create("") }
    }
}
