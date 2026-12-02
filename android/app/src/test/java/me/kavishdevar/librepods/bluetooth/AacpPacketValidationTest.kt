package me.kavishdevar.librepods.bluetooth

import me.kavishdevar.librepods.bluetooth.AACPManager.Companion.AudioSourceType
import me.kavishdevar.librepods.bluetooth.AACPManager.Companion.ControlCommandIdentifiers
import me.kavishdevar.librepods.bluetooth.AACPManager.Companion.Opcodes
import me.kavishdevar.librepods.bluetooth.AACPManager.Companion.StemPressBudType
import me.kavishdevar.librepods.bluetooth.AACPManager.Companion.StemPressType
import org.junit.Assert.*
import org.junit.Test

class AacpPacketValidationTest {
    private val manager = AACPManager()

    @Test fun interactiveControlAdmissionMatchesTheWireIdentifiersAndByteRanges() {
        val values = linkedMapOf(
            ControlCommandIdentifiers.LISTENING_MODE.value to 1..4,
            ControlCommandIdentifiers.CONVERSATION_DETECT_CONFIG.value to 1..2,
            ControlCommandIdentifiers.ADAPTIVE_VOLUME_CONFIG.value to 1..2,
            ControlCommandIdentifiers.STEM_CONFIG.value to 0..15
        )
        assertArrayEquals(values.keys.toByteArray(), NativeAacp.interactiveControlIdentifiers())
        for (identifier in Byte.MIN_VALUE..Byte.MAX_VALUE) for (value in Byte.MIN_VALUE..Byte.MAX_VALUE) {
            val wireId = identifier.toByte()
            val accepted = NativeAacp.isInteractiveControlValue(wireId, value.toByte())
            assertEquals("identifier=$identifier value=$value", values[wireId]?.contains(value) == true, accepted)
            if (accepted) {
                val packet = manager.createFramedControlCommandPacket(wireId, byteArrayOf(value.toByte()))
                val decoded = AACPManager.ControlCommand.fromByteArray(packet)
                assertEquals(wireId, decoded.identifier)
                assertArrayEquals(byteArrayOf(value.toByte()), decoded.value)
            }
        }
    }

    @Test fun outboundStartupKeepsHandshakeAndFramedRequestsDistinct() {
        val header = byteArrayOf(4, 0, 4, 0)
        val handshake = byteArrayOf(0, 0, 4, 0, 1, 0, 2, 0, 0, 0, 0, 0, 0, 0, 0, 0)
        assertArrayEquals(handshake, NativeAacp.encodeStartupRequest(Opcodes.STARTUP_HANDSHAKE, 0))
        val notification = byteArrayOf(0x0f, 0, -1, -1, -1, -1)
        val features = byteArrayOf(0x4d, 0, -41, 0, 0, 0, 0, 0, 0, 0)
        val allKeys = byteArrayOf(0x30, 0, 5, 0)
        val equalizer = byteArrayOf(0x29, 0, 0, -1, -1, -1, -1, -1, -1, -1)
        for ((payload, keyMask) in listOf(notification to 0, features to 0, allKeys to 5, equalizer to 0)) {
            assertArrayEquals(header + payload, NativeAacp.encodeStartupRequest(payload[0], keyMask.toByte()))
        }
        assertArrayEquals(header + byteArrayOf(0x30, 0, 1, 0),
            NativeAacp.encodeStartupRequest(0x30, 1))
        assertArrayEquals(
            header + byteArrayOf(0x17, 0, 0, 0, 0x10, 0, 4, 0, 8, 1, 0x22, 0),
            NativeAacp.encodeStartupRequest(Opcodes.HEADTRACKING, 0)
        )
    }

    @Test fun truncatedPacketsNeverReachFixedOffsetCallbacks() {
        val minimums = mapOf(0x04 to 22, 0x09 to 11, 0x06 to 8, 0x19 to 8,
            0x4B to 10, 0x31 to 7, 0x0E to 13, 0x2E to 9, 0x11 to 12,
            0x1D to 7, 0x63 to 13, 0x53 to 140)
        for ((opcode, minimum) in minimums) {
            val packet = byteArrayOf(4, 0, 4, 0, opcode.toByte(), 0) + ByteArray(minimum - 6)
            for (length in 0 until minimum) {
                assertTrue("opcode=$opcode length=$length", NativeAacp.inspectFrame(packet.copyOf(length)) < 0)
            }
            assertEquals(opcode.toByte(), NativeAacp.inspectFrame(packet).toByte())
        }
    }

    @Test fun invalidHeadersAndUnknownOpcodesRetainTheirSeparateAdmissionRules() {
        val header = byteArrayOf(4, 0, 4, 0)
        assertEquals(NativeAacp.INVALID_HEADER, NativeAacp.inspectFrame(byteArrayOf()))
        assertEquals(NativeAacp.INVALID_HEADER, NativeAacp.inspectFrame(ByteArray(200)))
        assertEquals(NativeAacp.SHORT_HEADER, NativeAacp.inspectFrame(header))
        assertEquals(NativeAacp.SHORT_HEADER, NativeAacp.inspectFrame(header + (-1).toByte()))
        assertEquals(255L, NativeAacp.inspectFrame(header + byteArrayOf(-1, -1)))
        assertEquals(NativeAacp.TRUNCATED_PAYLOAD, NativeAacp.inspectFrame(header + byteArrayOf(0x09, 0)))
    }

    @Test fun generalAdmissionMatchesTheBorrowedHeadTrackingEnvelope() {
        val report = byteArrayOf(4, 0, 4, 0, 0x17, 0, 0, 0, 0x10, 0, 0, 1) + ByteArray(256)
        assertEquals(0x17L, NativeAacp.inspectFrame(report))
        assertTrue(RtBuddyHeadTracking.complete(report))
        for (bad in listOf(report.copyOf(11), report.copyOf(report.size - 1),
            report.copyOf().apply { this[5] = 1 },
            report.copyOf().apply { this[10] = 1 })) {
            assertEquals(NativeAacp.TRUNCATED_PAYLOAD, NativeAacp.inspectFrame(bad))
            assertFalse(RtBuddyHeadTracking.complete(bad))
        }
    }

    @Test fun headphoneFrameAdmissionKeepsLengthPrecedenceAndIdentifierClassification() {
        val packet = ByteArray(140).apply {
            byteArrayOf(4, 0, 4, 0, 0x53).copyInto(this)
        }
        for (identifier in 0..255) {
            packet[6] = identifier.toByte()
            assertEquals(NativeAacp.TRUNCATED_PAYLOAD, NativeAacp.inspectFrame(packet.copyOf(139)))
            assertEquals(NativeAacp.HEADPHONE_WRONG_SIZE.toLong(), NativeAacp.inspectFrame(packet.copyOf(141)) ushr 8)
            val expected = if (identifier == 0x84) 0 else NativeAacp.HEADPHONE_WRONG_IDENTIFIER
            val frame = NativeAacp.inspectFrame(packet)
            assertEquals(Opcodes.HEADPHONE_ACCOMMODATION, frame.toByte())
            assertEquals(expected.toLong(), frame ushr 8)
        }
    }

    @Test fun validProximityKeysAndFirmwareSingleKeyReplyAreAccepted() {
        val irk = ByteArray(16) { it.toByte() }
        val enc = ByteArray(16) { (it + 16).toByte() }
        val header = byteArrayOf(4, 0, 4, 0, 0x31, 0, 2)
        val first = byteArrayOf(1, 0, 16, 0) + irk
        val second = byteArrayOf(4, 0, 16, 0) + enc
        val keys = manager.parseProximityKeysResponse(header + first + second)
        assertEquals(listOf(AACPManager.Companion.ProximityKeyType.IRK,
            AACPManager.Companion.ProximityKeyType.ENC_KEY), keys.keys.toList())
        assertArrayEquals(irk, keys[AACPManager.Companion.ProximityKeyType.IRK])
        assertArrayEquals(enc, keys[AACPManager.Companion.ProximityKeyType.ENC_KEY])
        val firmwareReply = manager.parseProximityKeysResponse(header + first)
        assertEquals(1, firmwareReply.size)
        assertArrayEquals(irk, firmwareReply[AACPManager.Companion.ProximityKeyType.IRK])
    }

    @Test fun proximityKeysSupportEmptyRepliesAndAnEncryptionOffsetAbove65535() {
        val header = byteArrayOf(4, 0, 4, 0, 0x31, 0, 0)
        assertTrue(manager.parseProximityKeysResponse(header).isEmpty())
        header[6] = 1
        assertTrue(manager.parseProximityKeysResponse(header + byteArrayOf(2, 0, 0, 0)).isEmpty())

        // 254 unknown records of 4 + 255 bytes place the only key past a 16-bit offset.
        val unknownRecords = ByteArray(254 * 259).apply {
            for (offset in indices step 259) {
                this[offset] = 2
                this[offset + 2] = -1
            }
        }
        header[6] = -1
        val value = ByteArray(16) { (it + 42).toByte() }
        val keys = manager.parseProximityKeysResponse(header + unknownRecords + byteArrayOf(4, 0, 16, 0) + value)
        assertEquals(setOf(AACPManager.Companion.ProximityKeyType.ENC_KEY), keys.keys)
        assertArrayEquals(value, keys[AACPManager.Companion.ProximityKeyType.ENC_KEY])
    }

    @Test fun truncatedKeyFieldsDoNotPublishPartialOrInvalidKeyMaterial() {
        val packet = byteArrayOf(4, 0, 4, 0, 0x31, 0, 1, 1, 0, 16, 0) + ByteArray(16)
        for (length in 0 until packet.size) {
            try {
                manager.parseProximityKeysResponse(packet.copyOf(length))
                fail("Accepted truncated key of length $length")
            } catch (_: IllegalArgumentException) { }
        }
        packet[9] = 0xFF.toByte()
        try {
            manager.parseProximityKeysResponse(packet)
            fail("Accepted unsigned 255-byte key from a 16-byte payload")
        } catch (_: IllegalArgumentException) { }
    }

    @Test fun proximityKeysKeepWireOrderAndTheLastValueForEachKnownType() {
        val header = byteArrayOf(4, 0, 4, 0, 0x31, 0, 4)
        val unknown = byteArrayOf(2, 0, 2, 0, 9, 8)
        val encryption = byteArrayOf(4, 0, 16, 0) + ByteArray(16) { 3 }
        val identity = byteArrayOf(1, 0, 16, 0) + ByteArray(16) { 7 }
        val replacement = byteArrayOf(4, 0, 16, 0) + ByteArray(16) { 5 }
        val packet = header + unknown + encryption + identity + replacement
        val keys = manager.parseProximityKeysResponse(packet)
        packet.fill(0)
        assertEquals(listOf(AACPManager.Companion.ProximityKeyType.ENC_KEY,
            AACPManager.Companion.ProximityKeyType.IRK), keys.keys.toList())
        assertArrayEquals(ByteArray(16) { 5 }, keys[AACPManager.Companion.ProximityKeyType.ENC_KEY])
        assertArrayEquals(ByteArray(16) { 7 }, keys[AACPManager.Companion.ProximityKeyType.IRK])

        val expectsTwo = header.copyOf().apply { this[6] = 2 }
        assertThrows(IllegalArgumentException::class.java) {
            manager.parseProximityKeysResponse(expectsTwo + unknown)
        }
        assertThrows(IllegalArgumentException::class.java) {
            manager.parseProximityKeysResponse(expectsTwo + identity + encryption.copyOf(3))
        }
    }

    @Test fun shortAudioSourceAndEmptyInformationFailPredictably() {
        for (length in 0..12) {
            try {
                manager.parseAudioSourceResponse(ByteArray(length))
                fail("Accepted short audio source")
            } catch (_: IllegalArgumentException) { }
        }
        try {
            manager.parseInformationPacket(byteArrayOf(4, 0, 4, 0, 0x1D, 0, 0))
            fail("Accepted information with no fields")
        } catch (_: IllegalArgumentException) { }
    }

    @Test fun informationFieldsHandlePaddingAndPreserveKotlinUtf8Replacement() {
        val header = byteArrayOf(4, 0, 4, 0, 0x1d, 0, 2, -43, 0, 4, 0, 0)
        val name = "耳机 🎧"
        val malformedUtf8 = byteArrayOf(0xed.toByte(), 0xa0.toByte(), 0x80.toByte())
        val short = header + name.encodeToByteArray() + 0.toByte() + malformedUtf8
        val partial = manager.parseInformationPacket(short)
        assertEquals(name, partial.name)
        assertEquals(malformedUtf8.decodeToString(), partial.modelNumber)
        assertEquals("", partial.manufacturer)
        assertEquals("", partial.version3)

        val fields = listOf(name, "A3048", "Apple Inc.", "S", "V1", "V2", "H", "U", "L", "R", "V3")
        val full = header + fields.joinToString("\u0000\u0000", postfix = "\u0000extra").encodeToByteArray()
        assertEquals(AACPManager.Companion.AirPodsInformation(name, "A3048", "Apple Inc.",
            "S", "V1", "V2", "H", "U", "L", "R", "V3"), manager.parseInformationPacket(full))
    }

    @Test fun informationFieldsPreserveReplacementForConsecutiveMalformedBytes() {
        val header = byteArrayOf(4, 0, 4, 0, 0x1d, 0, 0, 4, 0)
        val name = "AirPods".encodeToByteArray()
        val malformedFields = listOf(
            byteArrayOf(-19, -96, -128, -19, -65, -65),
            byteArrayOf(-32, -128, -128, -31, -128, 65),
            byteArrayOf(-16, -113, -65, -65, -12, -112, -128, -128),
            byteArrayOf(-16, -112, -128, -128, -30, -126),
            byteArrayOf(-128, -64, -81, -1, -30, -126, -84),
        )
        for (malformed in malformedFields) {
            val packet = header + malformed + 0.toByte() + name
            val information = manager.parseInformationPacket(packet)
            assertEquals(malformed.decodeToString(), information.name)
            assertEquals("AirPods", information.modelNumber)
        }
    }

    @Test fun informationFieldsKeepWireOrderAcrossTheNativeBufferLimit() {
        val header = byteArrayOf(4, 0, 4, 0, 0x1d, 0, 0, 4, 0)
        val suffix = "\u0000\u0000A3048".encodeToByteArray()
        val nameEnding = "耳🎧"
        val fixedSize = header.size + suffix.size + nameEnding.encodeToByteArray().size
        for (packetSize in listOf(261, 262, 263, 1024)) {
            val name = "A".repeat(packetSize - fixedSize) + nameEnding
            val packet = header + name.encodeToByteArray() + suffix
            val information = manager.parseInformationPacket(packet)
            assertEquals(name, information.name)
            assertEquals("A3048", information.modelNumber)
            assertEquals("", information.manufacturer)
        }
    }

    @Test fun connectedDevicesUseWireOrderAndRejectTruncatedRecords() {
        val header = byteArrayOf(4, 0, 4, 0, 0x2e, 0, 0, 0, 2)
        val first = byteArrayOf(0x11, 0x22, 0x33, 0x44, 0x55, 0x66, -1, -128)
        val second = byteArrayOf(0xaa.toByte(), 0xbb.toByte(), 0xcc.toByte(), -35, -18, -1, 1, 2)
        val previous = AACPManager.Companion.ConnectedDevice("11:22:33:44:55:66", 0, 0, "Mac")
        manager.javaClass.getDeclaredField("connectedDevices").apply { isAccessible = true }
            .set(manager, listOf(previous))
        val packet = header + first + second + 0x7f.toByte()
        val expected = listOf(previous.copy(info1 = -1, info2 = -128),
            AACPManager.Companion.ConnectedDevice("AA:BB:CC:DD:EE:FF", 1, 2, null))
        assertEquals(expected, manager.parseConnectedDevicesResponse(packet))
        // Direct calls historically validate the opcode and count. Receive also validates the prefix.
        val wrongPrefix = packet.copyOf().apply { this[0] = 0 }
        assertEquals(expected, manager.parseConnectedDevicesResponse(wrongPrefix))
        assertEquals(NativeAacp.INVALID_HEADER, NativeAacp.inspectFrame(wrongPrefix))
        assertThrows(IllegalArgumentException::class.java) {
            manager.parseConnectedDevicesResponse(header + first + second.copyOf(7))
        }
        assertThrows(IllegalArgumentException::class.java) {
            manager.parseConnectedDevicesResponse(header.copyOf().apply { this[4] = 0x1d } + first + second)
        }
        val many = header.copyOf().apply { this[8] = -1 } + ByteArray(255 * 8) + 0x7f.toByte()
        assertEquals(255, manager.parseConnectedDevicesResponse(many).size)
        assertTrue(manager.parseConnectedDevicesResponse(header.copyOf().apply { this[8] = 0 }).isEmpty())
    }

    @Test fun binaryRoutingReplyPreservesDeviceTypePriorityAndIndependentTags() {
        val header = byteArrayOf(4, 0, 4, 0, 0x11, 0, 0xff.toByte(), 5, 4, 3, 2, 1)
        fun flags(tags: String): Int {
            val frame = NativeAacp.inspectFrame(header + tags.encodeToByteArray())
            assertEquals(0x11.toByte(), frame.toByte())
            val reply = frame ushr 8
            assertEquals("01:02:03:04:05:FF", NativeAacp.senderAddress(reply))
            return NativeAacp.senderMetadata(reply).toInt()
        }

        val both = flags("Android\u0000iPad\u0000SetOwnershipToFalse\u0000ReverseBannerTapped\u0000ShowNearbyUI")
        assertEquals("iPad", NativeAacp.routingDeviceType(both))
        assertEquals(7, both and 7)
        val names = listOf("iPad", "Mac", "iPhone", "Linux", "Android")
        for ((priority, name) in names.withIndex()) {
            assertEquals(name, NativeAacp.routingDeviceType(flags(name)))
            for (other in names.drop(priority + 1)) {
                assertEquals(name, NativeAacp.routingDeviceType(flags("$name\u0000$other")))
                assertEquals(name, NativeAacp.routingDeviceType(flags("$other\u0000$name")))
            }
        }
        assertEquals(NativeAacp.SET_OWNERSHIP_TO_FALSE, flags("SetOwnershipToFalse"))
        assertEquals(NativeAacp.REVERSE_BANNER_TAPPED, flags("ReverseBannerTapped"))
        assertEquals(NativeAacp.SHOW_NEARBY_UI, flags("ShowNearbyUI"))
        assertEquals(0, flags("setOwnershipToFalse\u0000ShowNearby"))
        assertNull(NativeAacp.routingDeviceType(0))
    }

    @Test fun binaryRoutingReplyKeepsPrefixMatchesAndTagsAtTheBufferBoundary() {
        // The parser scans all bytes, including the address, and accepts exact ASCII tags in binary data.
        val header = byteArrayOf(4, 0, 4, 0, 0x11, 0) + "Linux!".encodeToByteArray()
        val tags = "Android\u0000iPhone\u0000Mac\u0000ShowNearbyUI\u0000ReverseBannerTapped".encodeToByteArray()
        val prefixOnly = NativeAacp.inspectFrame(header) ushr 8
        assertEquals("21:78:75:6E:69:4C", NativeAacp.senderAddress(prefixOnly))
        assertEquals("Linux", NativeAacp.routingDeviceType(NativeAacp.senderMetadata(prefixOnly).toInt()))
        assertEquals(NativeAacp.TRUNCATED_PAYLOAD, NativeAacp.inspectFrame(header.copyOf(11)))

        for (size in listOf(255, 256, 257, 1024)) {
            val packet = header + ByteArray(size - header.size - tags.size) { -1 } + tags
            val reply = NativeAacp.inspectFrame(packet) ushr 8
            val flags = NativeAacp.senderMetadata(reply).toInt()
            assertEquals("21:78:75:6E:69:4C", NativeAacp.senderAddress(reply))
            assertEquals("Mac", NativeAacp.routingDeviceType(flags))
            assertEquals(NativeAacp.SHOW_NEARBY_UI or NativeAacp.REVERSE_BANNER_TAPPED, flags and 7)
            val truncatedTag = NativeAacp.inspectFrame(packet.copyOf(size - 1)) ushr 8
            assertEquals(NativeAacp.SHOW_NEARBY_UI, NativeAacp.senderMetadata(truncatedTag).toInt() and 7)
        }
    }

    @Test fun audioSourceKeepsAddressByteOrderAndUnsignedOctets() {
        val prefix = byteArrayOf(4, 0, 4, 0, 0x0e, 0, -1, 1, 0, -128, 0x32, -86)
        val address = "AA:32:80:00:01:FF"
        for (type in AudioSourceType.entries) {
            assertEquals(address to type, manager.parseAudioSourceResponse(prefix + type.value + 0x44.toByte()))
        }
        for (kind in 0..255) {
            val packet = prefix + kind.toByte()
            val inspected = NativeAacp.inspectFrame(packet)
            assertEquals(0x0e.toByte(), inspected.toByte())
            assertEquals(NativeAacp.decodeAudioSource(packet), inspected ushr 8)
        }
        val alternatePrefix = (prefix + AudioSourceType.NONE.value).apply { this[0] = 0 }
        assertEquals(address to AudioSourceType.NONE, manager.parseAudioSourceResponse(alternatePrefix))
        assertEquals(NativeAacp.INVALID_HEADER, NativeAacp.inspectFrame(alternatePrefix))
        assertThrows(IllegalArgumentException::class.java) {
            manager.parseAudioSourceResponse(prefix + 0xff.toByte())
        }
        assertThrows(IllegalArgumentException::class.java) {
            manager.parseAudioSourceResponse(prefix.copyOf().apply { this[4] = 0x11 } + 1.toByte())
        }
    }

    @Test fun stemPressKeepsEveryPressAndBudPairAndRejectsMalformedEvents() {
        val prefix = byteArrayOf(4, 0, 4, 0, 0x19, 0x7f)
        for (press in StemPressType.entries) {
            for (bud in StemPressBudType.entries) {
                val packet = prefix + press.value + bud.value
                val inspected = NativeAacp.inspectFrame(packet)
                assertEquals(0x19.toByte(), inspected.toByte())
                assertEquals(press to bud, manager.parseStemPressEvent((inspected ushr 8).toInt()))
                assertEquals(press to bud, manager.parseStemPressResponse(packet))
            }
        }
        val singleLeft = prefix + 5.toByte() + 1.toByte()
        val alternatePrefix = singleLeft.copyOf().apply { this[0] = 0 }
        assertEquals(manager.parseStemPressResponse(singleLeft), manager.parseStemPressResponse(alternatePrefix))
        assertEquals(NativeAacp.INVALID_HEADER, NativeAacp.inspectFrame(alternatePrefix))
        assertEquals(NativeAacp.TRUNCATED_PAYLOAD, NativeAacp.inspectFrame(singleLeft.copyOf(7)))
        val extended = NativeAacp.inspectFrame(singleLeft.copyOf(9))
        assertEquals(0x19.toByte(), extended.toByte())
        assertEquals(NativeAacp.INVALID_STEM_PRESS_SIZE, (extended ushr 8).toInt())
        for (bad in listOf(singleLeft.copyOf(7), singleLeft.copyOf(9),
            singleLeft.copyOf().apply { this[4] = 0x0e },
            singleLeft.copyOf().apply { this[6] = 4 },
            singleLeft.copyOf().apply { this[7] = 3 })) {
            assertThrows(IllegalArgumentException::class.java) { manager.parseStemPressResponse(bad) }
        }
    }
}
