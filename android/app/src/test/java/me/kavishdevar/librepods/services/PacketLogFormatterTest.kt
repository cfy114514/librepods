package me.kavishdevar.librepods.services

import org.junit.Assert.*
import org.junit.Test

class PacketLogFormatterTest {
    private val formatter = PacketLogFormatter()

    @Test fun repeatsReuseBothFormattedStringsWithoutChangingRawText() {
        val bytes = byteArrayOf(0, 1, 0x7F, 0x80.toByte(), 0xFF.toByte())
        formatter.format(bytes, "AirPods")
        val received = formatter.received
        val entry = formatter.entry
        assertEquals("Data received: 00 01 7F 80 FF", received)
        assertEquals("AirPods: 00 01 7F 80 FF", entry)
        repeat(100_000) {
            formatter.format(bytes.copyOf(), "AirPods")
            assertSame(received, formatter.received)
            assertSame(entry, formatter.entry)
        }
    }
    @Test fun callerMutationAndChangedLengthsCannotHideChangedBytes() {
        val bytes = byteArrayOf(1, 2)
        formatter.format(bytes, "AirPods")
        val first = formatter.entry
        bytes[1] = 3
        formatter.format(bytes, "AirPods")
        assertNotSame(first, formatter.entry)
        assertEquals("AirPods: 01 02", first)
        assertEquals("AirPods: 01 03", formatter.entry)
        formatter.format(byteArrayOf(1), "AirPods")
        assertEquals("AirPods: 01", formatter.entry)
        formatter.format(byteArrayOf(1, 0), "AirPods")
        assertEquals("AirPods: 01 00", formatter.entry)
        assertEquals("Data received: 01 00", formatter.received)
    }
    @Test fun changedSourcesCannotReuseAnotherSourcesHistoryLabel() {
        val bytes = byteArrayOf(1)
        formatter.format(bytes, "AirPods")
        val first = formatter.entry
        formatter.format(bytes, "Other")
        assertNotSame(first, formatter.entry)
        assertEquals("Data received: 01", formatter.received)
        assertEquals("Other: 01", formatter.entry)
    }

    @Test fun keyReplyPayloadsAreHiddenInNewAndRestoredDiagnostics() {
        val reply = byteArrayOf(4, 0, 4, 0, 0x31, 0, 1, 1, 0, 16, 0) + ByteArray(16) { 0x54 }
        val hexFormat = HexFormat { upperCase = true; bytes.byteSeparator = " " }
        val expected = "AirPods: Proximity key response (27 bytes, payload hidden)"
        for (packet in listOf(reply, reply.copyOf().apply { this[0] = 0 })) {
            formatter.format(packet, "AirPods")
            assertEquals(expected, formatter.entry)
            assertEquals("Data received: Proximity key response (27 bytes, payload hidden)", formatter.received)
            assertEquals(expected, PacketLogFormatter.redactStoredEntry("AirPods: ${packet.toHexString(hexFormat)}"))
        }
        assertEquals(expected, PacketLogFormatter.redactStoredEntry(expected))
        val unrelated = "AirPods: 04 00 04 00 19 00 31 31"
        assertEquals(unrelated, PacketLogFormatter.redactStoredEntry(unrelated))
    }

    @Test fun liveDiagnosticsRedactOnlyTheOpcodeAtIndexFour() {
        val hex = HexFormat { upperCase = true; bytes.byteSeparator = " " }
        for (size in listOf(0, 1, 4, 5, 511, 512, 513, 1_025, 2_048)) {
            val packet = ByteArray(size) { index -> (index * 73).toByte() }
            val normal = packet.toHexString(hex)
            formatter.format(packet, "AirPods")
            assertEquals("AirPods: $normal", formatter.entry)
            assertEquals("Data received: $normal", formatter.received)
            if (size >= 5) {
                packet[4] = 0x31
                formatter.format(packet, "AirPods")
                assertEquals("AirPods: Proximity key response ($size bytes, payload hidden)", formatter.entry)
            }
        }
    }

    @Test fun restoredRedactionUsesFixedUtf16PositionsEvenInMalformedText() {
        val prefix = "AirPods: 🎧\uD800" + "x".repeat(9)
        assertEquals("AirPods: Proximity key response (5 bytes, payload hidden)",
            PacketLogFormatter.redactStoredEntry(prefix + "31"))
        val atOpcode = prefix + "31 Z\uDC00"
        assertEquals("AirPods: Proximity key response (6 bytes, payload hidden)",
            PacketLogFormatter.redactStoredEntry(atOpcode))
        val longEntry = atOpcode + "\u0000\uD800\uDC00".repeat(20_000)
        assertEquals("AirPods: Proximity key response (20006 bytes, payload hidden)",
            PacketLogFormatter.redactStoredEntry(longEntry))
        for (other in listOf(prefix + " 31", prefix.takeLast(11) + "31", prefix + "3", "X$longEntry")) {
            assertSame(other, PacketLogFormatter.redactStoredEntry(other))
        }
    }
    @Test fun oversizedPacketsAreFormattedButNotRetainedAsMemoizedHistory() {
        val formatter = PacketLogFormatter(2)
        formatter.format(byteArrayOf(1), "AirPods")
        val small = formatter.entry
        val large = byteArrayOf(1, 2, 3)
        formatter.format(large, "AirPods")
        val first = formatter.entry
        assertEquals("AirPods: 01 02 03", first)
        formatter.format(large, "AirPods")
        assertNotSame(first, formatter.entry)
        formatter.format(byteArrayOf(1), "AirPods")
        assertNotSame(small, formatter.entry)
    }
    @Test fun clearReleasesTheMemoizedTextAndEmptyPacketsKeepTheirOriginalText() {
        formatter.format(byteArrayOf(), "AirPods")
        val empty = formatter.entry
        assertEquals("Data received: ", formatter.received)
        assertEquals("AirPods: ", empty)
        formatter.clear()
        assertEquals("", formatter.received)
        assertEquals("", formatter.entry)
        formatter.format(byteArrayOf(), "AirPods")
        assertNotSame(empty, formatter.entry)
    }
    @Test fun serializedConcurrentCallersAlwaysReceiveTheirOwnPacketAndSource() {
        val workers = java.util.concurrent.Executors.newFixedThreadPool(4)
        try {
            val jobs = (0..3).map { index -> workers.submit {
                repeat(5_000) {
                    val entry = synchronized(formatter) {
                        formatter.format(byteArrayOf(index.toByte()), "Source-$index")
                        formatter.entry
                    }
                    assertEquals("Source-$index: 0$index", entry)
                }
            } }
            jobs.forEach { it.get(5, java.util.concurrent.TimeUnit.SECONDS) }
        } finally { workers.shutdownNow() }
    }
}
