package me.kavishdevar.librepods.bluetooth

import org.junit.Assert.*
import org.junit.Test

class RenamePacketsTest {
    private val manager = AACPManager()
    @Test fun asciiKeepsTheDocumentedWireFormat() {
        val framed = byteArrayOf(4, 0, 4, 0, 0x1A, 0, 1, 3, 0, 65, 66, 67)
        assertArrayEquals(framed, manager.createFramedRenamePacket("ABC"))
    }
    @Test fun unicodeLengthMatchesActualUtf8Payload() {
        val name = "名称🎧"
        val bytes = name.toByteArray(Charsets.UTF_8)
        val packet = manager.createFramedRenamePacket(name)
        assertEquals(bytes.size, packet[7].toInt() and 255)
        assertArrayEquals(bytes, packet.copyOfRange(9, packet.size))
    }
    @Test fun maximumSizeByteDoesNotOverflowPayloadLength() {
        val name = "🎧".repeat(63) + "éa"
        val packet = manager.createFramedRenamePacket(name)
        assertEquals(255, packet[7].toInt() and 255)
        assertEquals(264, packet.size)
        assertEquals(0, packet[8].toInt())
        assertArrayEquals(name.toByteArray(Charsets.UTF_8), packet.copyOfRange(9, packet.size))
        assertThrows(IllegalArgumentException::class.java) { manager.createFramedRenamePacket(name + "a") }
    }
    @OptIn(ExperimentalStdlibApi::class)
    @Test fun wireNamePreservesWhitespaceAndUnicodeWithoutNormalization() {
        val name = "\u00A0\u0085e\u0301\uD800\uDC00\uDBFF\uDFFF\u202F"
        val framed = "040004001a00011200c2a0c28565cc81f0908080f48fbfbfe280af".hexToByteArray()
        assertArrayEquals(framed, manager.createFramedRenamePacket(name))
    }
    @Test fun invalidNamesAreRejectedBeforePacketConstruction() {
        for (name in listOf("", "a".repeat(256), "名".repeat(86), "bad\uD800"))
            assertThrows(IllegalArgumentException::class.java) { manager.createFramedRenamePacket(name) }
    }
}
