package me.kavishdevar.librepods.core.bluetooth.aacp

import me.kavishdevar.librepods.core.bluetooth.aacp.packet.*
import me.kavishdevar.librepods.core.bluetooth.aacp.types.ControlCommand
import me.kavishdevar.librepods.core.bluetooth.aacp.types.ControlCommandIdentifier
import me.kavishdevar.librepods.core.bluetooth.aacp.types.MagicKeyType
import me.kavishdevar.librepods.core.bluetooth.aacp.types.MessageOpcode
import me.kavishdevar.librepods.core.devices.PacketDestination
import org.junit.Assert.*
import org.junit.Test

class ControlDiagnosticsTest {
    private fun frame(op: MessageOpcode, vararg data: Byte) = byteArrayOf(4, 0, 4, 0, op.value, 0) + data
    private val incoming = frame(MessageOpcode.CONTROL_COMMAND, 13, 2, 0, 0, 0)
    private val command = ControlCommand(ControlCommandIdentifier.LISTENING_MODE, byteArrayOf(2))

    @Test fun outboundOrUnknownFramesCannotMarkTheFirstSuccessfulConnection() {
        val log = ControlDiagnostics { 123L }
        assertFalse(log.record(ControlCommandPacket.create(command)))
        assertFalse(log.record(AACPPacket.createUnknownPacket(
            MessageOpcode.CONTROL_COMMAND, incoming, PacketDestination.HOST
        )))
        log.noteIncoming(MessageOpcode.MAC_ADDRESS.value, 10)
        log.clear()
        assertNull(log.firstResponse.value)
        assertTrue(log.packets.value.isEmpty())
    }

    @Test fun aParsedResponseSurvivesCollectorStartupAndDiagnosticsClears() {
        var now = 123L
        val log = ControlDiagnostics { now }
        assertTrue(log.record(ControlCommandPacket.parse(incoming)))
        assertTrue(log.packets.value.isEmpty())
        now = 234L
        log.configure(true)
        assertTrue(log.record(EarDetectionResponsePacket.parse(frame(MessageOpcode.EAR_DETECTION, 0, 1), true)))
        assertEquals(1, log.packets.value.size)
        log.clear()
        assertEquals(123L, log.firstResponse.value)
        assertTrue(log.packets.value.isEmpty())
    }

    @Test fun invalidHeadersAndTruncatedReportsAreRejected() {
        assertTrue(isControlMessage(incoming))
        for (size in 0..5) assertFalse(isControlMessage(incoming.copyOf(size)))
        for (i in listOf(0, 1, 2, 3, 5)) {
            assertFalse(isControlMessage(incoming.copyOf().apply { this[i] = 1 }))
        }
        for (size in 6..7) assertThrows(IllegalArgumentException::class.java) {
            ControlCommandPacket.parse(incoming.copyOf(size))
        }
        assertThrows(IllegalArgumentException::class.java) { InformationPacket.parse(frame(MessageOpcode.INFORMATION, 0, 0)) }
        assertThrows(IllegalArgumentException::class.java) {
            EarDetectionResponsePacket.parse(frame(MessageOpcode.EAR_DETECTION, 0), true)
        }
    }

    @Test fun traceIsOffByDefaultBoundedAndDiscardedWhenDisabled() {
        val log = ControlDiagnostics()
        val sent = ControlCommandPacket.create(command)
        log.record(sent)
        assertTrue(log.packets.value.isEmpty())
        log.configure(true)
        repeat(300) { log.noteIncoming(MessageOpcode.CAPABILITIES.value, it) }
        assertEquals(256, log.packets.value.size)
        assertEquals(44, (log.packets.value.first().packet as PacketSummary).byteCount)
        log.record(sent)
        assertArrayEquals(incoming, log.packets.value.last().packet.rawPacket)
        log.configure(false)
        log.record(sent)
        assertTrue(log.packets.value.isEmpty())
    }

    @Test fun sensitiveOrUnrecognizedPayloadsAreNotRetainedOrReplayable() {
        val log = ControlDiagnostics()
        log.configure(true)
        val data = ByteArray(16) { 23 }
        val proximity = MagicKeyResponsePacket(mapOf(MagicKeyType.IRK to data), data)
        log.record(proximity)
        log.record(ControlCommandPacket.create(ControlCommand(ControlCommandIdentifier.HEARING_AID, byteArrayOf(5))))
        for (op in listOf(MessageOpcode.RENAME, MessageOpcode.INFORMATION, MessageOpcode.MAC_ADDRESS,
            MessageOpcode.SMART_ROUTING, MessageOpcode.BATTERY_INFO, MessageOpcode.CONTROL_COMMAND)) {
            log.record(AACPPacket.createUnknownPacket(op, data))
        }
        assertEquals(8, log.packets.value.size)
        for (row in log.packets.value) {
            val entry = row.packet
            assertTrue(entry is PacketSummary)
            assertTrue(entry.payload.isEmpty())
            assertTrue(entry.rawPacket.isEmpty())
        }
        assertNull(log.firstResponse.value)
    }

    @Test fun biometricAndAudioStreamsDoNotFloodTheTrace() {
        val log = ControlDiagnostics()
        log.configure(true)
        repeat(50) {
            log.noteIncoming(MessageOpcode.MICROPHONE_STREAM.value, 89)
            log.noteIncoming(MessageOpcode.BUDDY_COMMAND.value, 16)
            log.record(AACPPacket.createUnknownPacket(MessageOpcode.MICROPHONE_STREAM, ByteArray(89)))
            log.record(AACPPacket.createUnknownPacket(MessageOpcode.BUDDY_COMMAND, ByteArray(16)))
        }
        assertTrue(log.packets.value.isEmpty())
    }

    @Test fun identicalReportsHaveDistinctIdsAndOldSnapshotsSurviveEveryWrapAndClear() {
        val log = ControlDiagnostics()
        log.configure(true)
        val history = mutableListOf<Pair<Long, List<DiagnosticEntry>>>()
        repeat(10_000) { index ->
            log.noteIncoming(MessageOpcode.CAPABILITIES.value, 5)
            val packets = log.packets.value
            assertEquals(minOf(256, index + 1), packets.size)
            assertEquals(index.toLong(), packets.last().id)
            assertEquals((index - 255L).coerceAtLeast(0), packets.first().id)
            if (index % 61 == 0) history.add(index.toLong() to packets)
        }
        log.configure(false)
        assertTrue(log.packets.value.isEmpty())
        history.forEach { (last, packets) ->
            assertEquals(((last - 255).coerceAtLeast(0)..last).toList(), packets.map { it.id })
            assertThrows(IndexOutOfBoundsException::class.java) { packets[-1] }
            assertThrows(IndexOutOfBoundsException::class.java) { packets[packets.size] }
        }
        log.configure(true)
        log.noteIncoming(MessageOpcode.CAPABILITIES.value, 5)
        assertEquals(10_000L, log.packets.value.single().id)
    }

    @Test fun entriesRejectExtendedValuesAndDisconnectFromMutatedSourceBuffers() {
        val value = byteArrayOf(1, 2)
        val mutable = ControlCommandPacket.create(ControlCommand(ControlCommandIdentifier.CHIME_VOLUME, value))
        val safe = DiagnosticEntry(1, mutable).packet as ControlCommandPacket
        value.fill(0)
        mutable.payload.fill(0)
        assertArrayEquals(byteArrayOf(1, 2), safe.controlCommand.value)
        assertFalse(safe.payload.contentEquals(mutable.payload))
        for (length in listOf(0, 5, 16, 1_024)) {
            val long = ControlCommandPacket.create(ControlCommand(ControlCommandIdentifier.CHIME_VOLUME, ByteArray(length)))
            val hidden = DiagnosticEntry(2, long).packet
            assertTrue(hidden is PacketSummary)
            assertTrue(hidden.rawPacket.isEmpty())
        }
    }

    @Test fun firmwareCountQuirkOnlyAppliesAtACompleteBoundary() {
        val header = frame(MessageOpcode.MAGIC_KEYS_RESPONSE, 2, 1, 0, 16, 0)
        val full = header + ByteArray(16)
        assertEquals(setOf(MagicKeyType.IRK), MagicKeyResponsePacket.parse(full).magicKeys.keys)
        for (size in 7 until full.size) {
            assertThrows(IllegalArgumentException::class.java) {
                MagicKeyResponsePacket.parse(full.copyOf(size))
            }
        }
        assertThrows(IllegalArgumentException::class.java) { MagicKeyResponsePacket.parse(full + byteArrayOf(4, 0)) }
        assertThrows(IllegalArgumentException::class.java) {
            MagicKeyResponsePacket.parse(full.copyOf().apply { this[9] = 15 })
        }
    }
}
