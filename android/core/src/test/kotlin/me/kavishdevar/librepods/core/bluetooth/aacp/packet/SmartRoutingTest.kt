package me.kavishdevar.librepods.core.bluetooth.aacp.packet

import me.kavishdevar.librepods.core.devices.AppleState
import me.kavishdevar.librepods.core.bluetooth.aacp.types.AudioSource
import me.kavishdevar.librepods.core.bluetooth.MacAddress
import me.kavishdevar.librepods.core.bluetooth.aacp.types.AudioSourceType
import me.kavishdevar.librepods.core.bluetooth.aacp.types.MessageOpcode
import org.junit.Assert.*
import org.junit.Test

class SmartRoutingTest {
    private val local = "00:11:22:33:44:55"
    private val remote = "88:99:AA:BB:CC:DD"
    private val host = "8899aabbccdd".hexToByteArray()
    private val record = host + byteArrayOf(1, 2)
    private val active = byteArrayOf(4, 0, 4, 0, 0x0e, 0) + host.reversedArray() + 2
    private val paired = byteArrayOf(4, 0, 4, 0, 0x2e, 0, 0, 0, 1) + record
    private val response = byteArrayOf(4, 0, 4, 0, 0x11, 0) + host.reversedArray()

    @Test fun listAndSourceAndRelayAgreeOnTheSameHost() {
        val source = AudioSourcePacket.parse(active)
        assertEquals(MessageOpcode.AUDIO_SOURCE, source.opcode)
        assertArrayEquals(active, source.rawPacket)
        assertEquals(AudioSourceType.MEDIA, source.audioSource.type)
        assertEquals(MacAddress(remote), source.audioSource.mac)
        assertEquals(source.audioSource.mac, ConnectedDevicesPacket.parse(paired).connectedDevices.single().macAddress)
        assertEquals(source.audioSource.mac, RoutingReply.parse(response)!!.sender)
    }

    @Test fun removeOnlyAnAudioSourceThatActuallyLeftTheReportedPeers() {
        val source = AudioSourcePacket.parse(active).audioSource.copy(type = AudioSourceType.CALL)
        val before = AppleState(audioSource = source)
        val empty = ConnectedDevicesPacket.parse(paired.copyOf(9).apply { this[8] = 0 })
        assertEquals(source, empty.updatePeers(before).audioSource)
        val joined = ConnectedDevicesPacket.parse(paired).updatePeers(before)
        assertEquals(source, joined.audioSource)
        assertEquals(AudioSource.NONE, empty.updatePeers(joined).audioSource)
        assertTrue(empty.updatePeers(joined).connectedDevices.isEmpty())
    }

    @Test fun noPartialStateOnTruncation() {
        for (n in active.indices) assertThrows(IllegalArgumentException::class.java) {
            AudioSourcePacket.parse(active.copyOf(n))
        }
        for (n in response.indices) assertNull(RoutingReply.parse(response.copyOf(n)))
        val two = paired.clone().apply { this[8] = 2 } + record
        for (n in two.indices) assertThrows(IllegalArgumentException::class.java) {
            ConnectedDevicesPacket.parse(two.copyOf(n))
        }
        assertEquals(2, ConnectedDevicesPacket.parse(two).connectedDevices.size)
        assertThrows(IllegalArgumentException::class.java) {
            ConnectedDevicesPacket.parse(paired.clone().apply { this[8] = -1 })
        }
        val zero = paired.copyOf(9).apply { this[8] = 0 }
        assertTrue(ConnectedDevicesPacket.parse(zero).connectedDevices.isEmpty())
    }

    @Test fun peerNamesFollowAddressesWithoutMutatingPreviousSnapshots() {
        val initial = ConnectedDevicesPacket.parse(paired).connectedDevices
        val reply = RoutingReply.parse(response + "MacBook SetOwnershipToFalse ReverseBannerTapped".encodeToByteArray())!!
        val labeled = reply.updateLabels(initial)
        assertNull(initial.single().type)
        assertTrue(reply.release && reply.reverse && !reply.showNearby)
        assertEquals("Mac", labeled.single().type)
        val newFrame = paired.copyOf(9).apply { this[8] = 2 } + ByteArray(8) + host + byteArrayOf(7, 8)
        val refreshed = ConnectedDevicesPacket.parse(newFrame).mergingTypes(labeled)
        assertNull(refreshed.first().type)
        assertEquals("Mac", refreshed.last().type)
        assertEquals(7.toByte(), refreshed.last().info1)
        assertNull(RoutingReply.parse(response.copyOf(6) + "MacXYZ".encodeToByteArray())!!.deviceType)
    }

    // Decode the limited relay format independently so a shifted field or a trailing zero fails.
    private fun unpack(packet: AACPPacket): Map<String, Any> {
        assertEquals(MessageOpcode.SMART_ROUTING, packet.opcode)
        val data = packet.payload
        var i = 6
        fun next() = data[i++].toInt() and 255
        fun readText(tag: Int): String {
            require(tag in 0x40..0x60)
            val start = i
            i += tag - 0x40
            return data.decodeToString(start, i)
        }
        assertArrayEquals(host.reversedArray(), data.copyOf(6))
        assertEquals(data.size - 8, next() + (next() shl 8))
        assertEquals(1, next())
        val result = mutableMapOf<String, Any>()
        repeat(next() - 0xe0) {
            val key = readText(next())
            assertFalse(result.containsKey(key))
            result[key] = when (val tag = next()) {
                1 -> true
                in 8..47 -> tag - 8
                0x30 -> next()
                0x31 -> next() + (next() shl 8)
                else -> readText(tag)
            }
        }
        assertEquals(data.size, i)
        return result
    }

    @Test fun streamingAndStoppedDictionariesAreComplete() {
        for (playing in listOf(false, true)) {
            val fields = unpack(SmartRouting.media(remote.lowercase(), local, playing))
            assertEquals(5, fields.size)
            assertEquals(if (playing) "YES" else "NO", fields["hostStreamingState"])
            assertEquals(local, fields["btAddress"])
            assertEquals("Android", fields["btName"])
            assertEquals(if (playing) 301 else 100, fields["otherDeviceAudioCategory"])
        }
    }

    @Test fun nearbyAndReverseAndJoinHaveNoOverwrittenBytesOrReferences() {
        val nearby = unpack(SmartRouting.takeover(remote, true))
        assertEquals(true, nearby["SmartRoutingKeyShowNearbyUI"])
        assertEquals(301, nearby["localscore"])
        assertEquals(100, unpack(SmartRouting.takeover(remote))["localscore"])
        assertEquals("ReverseBannerTapped", unpack(SmartRouting.reverse(remote))["reason"])
        assertEquals(6, unpack(SmartRouting.join(remote, local))["nearbyAudioScore"])
        assertThrows(IllegalArgumentException::class.java) { SmartRouting.media(remote, "bad", true) }
    }
}
