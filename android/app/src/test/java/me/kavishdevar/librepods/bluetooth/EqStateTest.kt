package me.kavishdevar.librepods.bluetooth

import me.kavishdevar.librepods.data.CustomEq
import me.kavishdevar.librepods.data.NativeEqualizer
import java.nio.ByteBuffer
import java.nio.ByteOrder
import org.junit.Assert.*
import org.junit.Test

class EqStateTest {
    private val manager = AACPManager()

    @Test fun headphoneEqReadbackPreservesTheDocumentedPhoneThenMediaFlags() {
        // docs/AAP Definitions.md: 53 00 84 00 02 02 [Phone] [Media], then four EQ blocks.
        val expectedEq = FloatArray(8) { it * 0.125f }
        val payload = ByteBuffer.allocate(128).order(ByteOrder.LITTLE_ENDIAN).apply {
            expectedEq.forEach { putFloat(it) }
            repeat(24) { putFloat(42f) }
        }.array()
        for (phone in listOf(false, true)) for (media in listOf(false, true)) {
            val manager = AACPManager()
            val packet = byteArrayOf(4, 0, 4, 0, 0x53, 0, 0x84.toByte(), 0, 2, 2,
                if (phone) 1 else 2, if (media) 1 else 2) + payload

            assertNull(manager.parseAndStoreHeadphoneEq(packet) { false })
            assertArrayEquals(FloatArray(8), manager.eqData, 0f)
            assertFalse(manager.eqOnPhone)
            assertFalse(manager.eqOnMedia)

            val decoded = manager.parseAndStoreHeadphoneEq(packet)

            assertEquals(phone, manager.eqOnPhone)
            assertEquals(media, manager.eqOnMedia)
            assertArrayEquals(expectedEq, decoded, 0f)
            assertArrayEquals(expectedEq, manager.eqData, 0f)
        }
    }

    @Test fun headphoneEqEncodingPreservesEveryWireByteAndRejectsMalformedReadback() {
        val gains = floatArrayOf(0f, -0f, 0.25f, -0.5f, 1f, -2f, 3.125f, Float.fromBits(0x7fc01234))
        val expected = ByteBuffer.allocate(140).order(ByteOrder.LITTLE_ENDIAN).apply {
            put(byteArrayOf(4, 0, 4, 0, 0x53, 0, 0x84.toByte(), 0, 2, 2, 2, 1))
            repeat(4) { gains.forEach { putInt(it.toRawBits()) } }
        }.array()
        val encoded = NativeEqualizer.encodeHeadphone(gains, 2, 1)
        assertArrayEquals(expected, encoded)
        for (malformed in listOf(encoded.copyOf(139), encoded.copyOf(141),
            encoded.copyOf().apply { this[6] = 0 })) {
            assertThrows(IllegalArgumentException::class.java) { manager.parseAndStoreHeadphoneEq(malformed) }
        }
    }

    @Test fun customEqKeepsBareAndFramedBytesAndSignedReadback() {
        val eq = CustomEq(258, 0, 50, 100)
        val bare = byteArrayOf(0x63, 0, 5, 0, 1, 2, 0, 50, 100)
        val framed = byteArrayOf(4, 0, 4, 0) + bare
        assertArrayEquals(bare, eq.toPacket())
        assertArrayEquals(framed, eq.toFramedPacket())
        assertEquals(eq.copy(state = 2), manager.parseCustomEqPacket(framed))

        val extended = framed.copyOf(14).apply { this[9] = -128 }
        assertEquals(eq.copy(state = -128), manager.parseCustomEqPacket(extended))
        val unusualLength = extended.copyOf().apply {
            this[6] = -1
            this[7] = 1
        }
        assertEquals(511, NativeEqualizer.decode(unusualLength).toInt() and 0xffff)
        extended[12] = -1
        assertThrows(IllegalArgumentException::class.java) { manager.parseCustomEqPacket(extended) }
        assertThrows(IllegalArgumentException::class.java) { manager.parseCustomEqPacket(framed.copyOf(12)) }
    }

    @Test fun eqBuffersCannotBeChangedByTheirCallerOrReader() {
        val source = FloatArray(8) { it.toFloat() }
        manager.setHeadphoneEqState(source, phone = true, media = false)
        source.fill(99f)
        manager.eqData.fill(42f)
        assertArrayEquals(FloatArray(8) { it.toFloat() }, manager.eqData, 0f)
        assertTrue(manager.eqOnPhone)
        assertFalse(manager.eqOnMedia)
    }

    @Test fun disconnectClearsBothEqFamiliesWithoutRetiringTheObserver() {
        val received = mutableListOf<CustomEq>()
        val observer = manager.registerCustomEqCallback { received.add(it) }
        val first = CustomEq(2, 65, 40, 70)
        manager.setHeadphoneEqState(FloatArray(8) { 0.5f }, phone = true, media = true)
        manager.setCustomEqState(first)
        manager.resetDeviceState()
        assertArrayEquals(FloatArray(8), manager.eqData, 0f)
        assertFalse(manager.eqOnPhone)
        assertFalse(manager.eqOnMedia)
        assertEquals(CustomEq(1, 50, 50, 50), manager.customEq)
        assertEquals(listOf(first), received)

        val next = CustomEq(2, 10, 20, 30)
        manager.setCustomEqState(next)
        assertEquals(listOf(first, next), received)
        observer.close()
        manager.setCustomEqState(first)
        assertEquals(listOf(first, next), received)
    }

    @Test fun aRetiredWriteCannotReplaceTheResetOrCurrentConnectionEq() {
        val old = FloatArray(8) { 0.8f }
        manager.setHeadphoneEqState(old, phone = true, media = true)
        manager.resetDeviceState()
        assertFalse(manager.setHeadphoneEqState(old, true, true) { false })
        assertArrayEquals(FloatArray(8), manager.eqData, 0f)
        val current = FloatArray(8) { 0.2f }
        assertTrue(manager.setHeadphoneEqState(current, false, true) { true })
        assertFalse(manager.setHeadphoneEqState(old, true, false) { false })
        assertArrayEquals(current, manager.eqData, 0f)
        assertFalse(manager.eqOnPhone)
        assertTrue(manager.eqOnMedia)
    }

    @Test fun disconnectedHeadphoneEqSendDoesNotChangeTheDeviceCache() {
        val previous = FloatArray(8) { 0.3f }
        manager.setHeadphoneEqState(previous, phone = false, media = true)
        val previousSocket = BluetoothConnectionManager.aacpSocket
        try {
            BluetoothConnectionManager.aacpSocket = null
            val packet = NativeEqualizer.encodeHeadphone(FloatArray(8) { 0.9f }, 1, 2)
            assertFalse(manager.sendPacket(packet))
            assertArrayEquals(previous, manager.eqData, 0f)
            assertFalse(manager.eqOnPhone)
            assertTrue(manager.eqOnMedia)
        } finally {
            BluetoothConnectionManager.aacpSocket = previousSocket
        }
    }
}
