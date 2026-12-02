package me.kavishdevar.librepods.bluetooth

import me.kavishdevar.librepods.bluetooth.AACPManager.Companion.ControlCommandIdentifiers
import java.util.concurrent.atomic.AtomicInteger
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class AacpStateTest {
    private val manager = AACPManager()

    @Test fun callerAndSnapshotMutationsCannotCorruptStoredDeviceState() {
        val id = ControlCommandIdentifiers.LISTENING_MODE
        val sent = byteArrayOf(2)
        manager.setControlCommandStatusValue(id, sent)
        sent[0] = 3
        manager.getControlCommandStatus(id)!!.value[0] = 4
        manager.getControlCommandStatusSnapshot()[0].value[0] = 1
        assertArrayEquals(byteArrayOf(2), manager.getControlCommandStatus(id)!!.value)
    }
    @Test fun changingCommandsKeepOnlyTheLatestValueForEachIdentifier() {
        val identifiers = ControlCommandIdentifiers.entries
        repeat(10_000) { index ->
            val identifier = identifiers[index % identifiers.size]
            val value = byteArrayOf(index.toByte())
            manager.setControlCommandStatusValue(identifier, value)
            assertArrayEquals(value, manager.getControlCommandStatus(identifier)?.value)
            assertTrue(manager.controlCommandStatusList.size <= identifiers.size)
        }
        assertEquals(identifiers.size, manager.controlCommandStatusList.size)
        assertEquals(identifiers.toSet(), manager.controlCommandStatusList.map { it.identifier }.toSet())
    }

    @Test fun replacingStatePreservesNotificationsIncludingRepeatedValues() {
        val identifier = ControlCommandIdentifiers.OWNS_CONNECTION
        val received = mutableListOf<Byte>()
        manager.observeCommand(identifier) { controlCommand ->
            received.add(controlCommand.value[0])
            assertArrayEquals(controlCommand.value, manager.getControlCommandStatus(identifier)?.value)
        }

        manager.setControlCommandStatusValue(identifier, byteArrayOf(1))
        assertTrue(manager.owns)
        manager.setControlCommandStatusValue(identifier, byteArrayOf(1))
        manager.setControlCommandStatusValue(identifier, byteArrayOf(2))

        assertFalse(manager.owns)
        assertEquals(listOf<Byte>(1, 1, 2), received)
        assertEquals(1, manager.controlCommandStatusList.size)
        assertArrayEquals(byteArrayOf(2), manager.getControlCommandStatus(identifier)?.value)
    }

    @Test fun eachParsedControlPacketNotifiesOnceWithItsStoredNormalizedValue() {
        val identifier = ControlCommandIdentifiers.LISTENING_MODE
        val received = mutableListOf<AACPManager.ControlCommand>()
        manager.observeCommand(identifier) { controlCommand ->
            received.add(controlCommand)
            assertArrayEquals(controlCommand.value, manager.getControlCommandStatus(identifier)?.value)
        }

        val values = listOf(byteArrayOf(1), byteArrayOf(2), byteArrayOf(2), byteArrayOf(0),
            byteArrayOf(-1, 0, -128, 0), byteArrayOf(0, 0, 0, -1))
        values.forEachIndexed { index, value ->
            val packet = manager.controlPacket(identifier.value, value)
            val parsed = manager.storeControlPacket(if (index >= 4) packet + ByteArray(20) else packet)
            assertEquals(AACPManager.ControlCommand.fromByteArray(packet), parsed)
            assertEquals(index + 1, received.size)
            assertEquals(parsed, received.last())
            assertEquals(1, manager.controlCommandStatusList.size)
        }

        val unknownPacket = manager.controlPacket(0x7F, byteArrayOf(1))
        assertNull(manager.storeControlPacket(unknownPacket))
        assertEquals(values.size, received.size)
    }

    @Test fun aListenerCanUpdateACommandWithoutLeavingDuplicateState() {
        val identifier = ControlCommandIdentifiers.LISTENING_MODE
        val received = mutableListOf<Byte>()
        manager.observeCommand(identifier) { controlCommand ->
            received.add(controlCommand.value[0])
            if (controlCommand.value[0] == 1.toByte()) {
                manager.setControlCommandStatusValue(identifier, byteArrayOf(2))
            }
        }
        manager.setControlCommandStatusValue(identifier, byteArrayOf(1))
        assertEquals(listOf<Byte>(1, 2), received)
        assertEquals(1, manager.controlCommandStatusList.size)
        assertArrayEquals(byteArrayOf(2), manager.getControlCommandStatus(identifier)?.value)
    }

    @Test fun simultaneousSendAndReceiveUpdatesCannotAppendDuplicateStates() {
        val identifier = ControlCommandIdentifiers.LISTENING_MODE
        val received = AtomicInteger()
        manager.observeCommand(identifier) { received.incrementAndGet() }
        runConcurrentWorkers(4, task = { worker ->
            repeat(2_500) { index ->
                manager.setControlCommandStatusValue(identifier, byteArrayOf((index + worker).toByte()))
            }
        }) {
            manager.setControlCommandStatusValue(identifier, byteArrayOf(42))
            assertEquals(10_001, received.get())
            assertEquals(1, manager.controlCommandStatusList.size)
            assertArrayEquals(byteArrayOf(42), manager.getControlCommandStatus(identifier)?.value)
        }
    }

    @Test fun reconnectKeepsAnExistingObserverWithoutAddingDuplicateCallbacks() {
        val identifier = ControlCommandIdentifiers.OWNS_CONNECTION
        val received = mutableListOf<Byte>()
        val observer = manager.observeCommand(identifier) { received.add(it.value[0]) }
        fun receive(value: Byte) {
            manager.storeControlPacket(
                manager.controlPacket(identifier.value, byteArrayOf(value))
            )
        }

        receive(1)
        assertTrue(manager.owns)
        manager.resetDeviceState()
        assertFalse(manager.owns)
        assertTrue(manager.controlCommandStatusList.isEmpty())
        receive(2)
        assertEquals(listOf<Byte>(1, 2), received)
        assertArrayEquals(byteArrayOf(2), manager.getControlCommandStatus(identifier)?.value)

        manager.unregisterControlCommandListener(identifier, observer)
        receive(1)
        assertEquals(listOf<Byte>(1, 2), received)
    }

    @Test fun observerCanUnregisterDuringNotificationWithoutSkippingOtherObservers() {
        val identifier = ControlCommandIdentifiers.LISTENING_MODE
        var firstCount = 0
        var secondCount = 0
        manager.observeCommand(identifier) {
            firstCount++
            manager.unregisterControlCommandListener(identifier, this)
        }
        manager.observeCommand(identifier) { secondCount++ }
        manager.setControlCommandStatusValue(identifier, byteArrayOf(1))
        manager.setControlCommandStatusValue(identifier, byteArrayOf(2))
        assertEquals(1, firstCount)
        assertEquals(2, secondCount)
    }

    @Test fun headerValidationAcceptsPayloadWithoutRequiringStringConversion() {
        val header = byteArrayOf(4, 0, 4, 0)
        assertTrue(AACPManager.hasExpectedHeader(header))
        assertTrue(AACPManager.hasExpectedHeader(header + ByteArray(10_000) { 0xFF.toByte() }))
        for (length in 0 until header.size) {
            assertFalse(AACPManager.hasExpectedHeader(header.copyOf(length)))
        }
        for (index in header.indices) {
            val corrupted = header.copyOf()
            corrupted[index] = 0x7F
            assertFalse(AACPManager.hasExpectedHeader(corrupted))
        }
    }

    @Test fun controlCodecKeepsFramingValueWidthAndZeroTrimming() {
        val header = byteArrayOf(4, 0, 4, 0)
        val identifier = 0xfe.toByte()
        val input = byteArrayOf(-1, 0, -128, 0, 3)
        val unframed = byteArrayOf(9, 0, identifier, -1, 0, -128, 0)
        assertArrayEquals(unframed, manager.createControlCommandPacket(identifier, input))
        assertArrayEquals(header + unframed, manager.createFramedControlCommandPacket(identifier, input))
        for (packet in listOf(unframed, header + unframed, header + header + header + unframed + 5.toByte())) {
            val command = AACPManager.ControlCommand.fromByteArray(packet)
            assertEquals(identifier, command.identifier)
            assertArrayEquals(byteArrayOf(-1, 0, -128), command.value)
        }
        val zero = manager.createControlCommandPacket(identifier, byteArrayOf())
        assertArrayEquals(byteArrayOf(0), AACPManager.ControlCommand.fromByteArray(zero).value)
        assertThrows(IllegalArgumentException::class.java) {
            AACPManager.ControlCommand.fromByteArray(header + unframed.copyOf(6))
        }
        assertThrows(IllegalArgumentException::class.java) {
            AACPManager.ControlCommand.fromByteArray(unframed.copyOf().apply { this[0] = 8 })
        }
    }
}
