package me.kavishdevar.librepods.bluetooth

import org.junit.Assert.*
import org.junit.Test

class TakeoverPacketsTest {
    private val self = "AA:BB:CC:DD:EE:FF"
    private val other = "10:20:30:40:50:60"
    private val third = "11:22:33:44:55:66"
    private fun manager(vararg hosts: String) = AACPManager().apply {
        javaClass.getDeclaredField("connectedDevices").apply { isAccessible = true }.set(this,
            hosts.map { AACPManager.Companion.ConnectedDevice(it, 0, 0, null) })
    }
    private fun owns(manager: AACPManager) = manager.controlPacket(
        AACPManager.Companion.ControlCommandIdentifiers.OWNS_CONNECTION.value, byteArrayOf(1))

    @Test fun tipiDictionariesKeepEveryByteFromThePreviousWriter() {
        val source = "a0:B1:c2:D3:e4:F5"
        val target = "01:23:45:67:89:ab"
        val expected = checkNotNull(javaClass.getResourceAsStream("/tipi-routing-packets.txt")).bufferedReader().useLines { lines ->
            lines.filterNot { it.isBlank() || it.startsWith("#") }.associate { line ->
                val (name, bytes) = line.split(' ')
                name to bytes.hexToByteArray()
            }
        }
        assertEquals(expected.keys, RoutingFixture.entries.map { it.resourceName }.toSet())
        val header = byteArrayOf(4, 0, 4, 0)
        for (request in RoutingFixture.entries) {
            val sender = source.takeIf { request.hasSource }
            assertArrayEquals(request.resourceName, header + expected.getValue(request.resourceName),
                request.packet(target, sender))
        }
        val frames = checkNotNull(NativeAacp.encodeNewRoutingDevice(source, target))
        assertEquals(2, frames.size)
        assertArrayEquals(header + expected.getValue("media_new"), frames[0])
        assertArrayEquals(header + expected.getValue("add_peer"), frames[1])
    }

    @Test fun newRoutingDeviceRejectsMalformedSourceAndTargetAddresses() {
        for (bad in listOf("", " $self", "$self\n", "GG:BB:CC:DD:EE:FF", "AA:BB:CC:DD:EE", "AA:BB:CC:DD:EE:FFF")) {
            assertNull(NativeAacp.encodeNewRoutingDevice(bad, other))
            assertNull(NativeAacp.encodeNewRoutingDevice(self, bad))
        }
    }

    @Test fun normalTakeoverKeepsProtocolOrderAndAddressesEveryOtherHost() {
        val manager = manager(self, other, third)
        val packets = manager.createTakeoverPackets(self, false)!!
        assertEquals(5, packets.size)
        assertArrayEquals(owns(manager), packets[0])
        assertArrayEquals(RoutingFixture.STOPPED.packet(other, self), packets[1])
        assertArrayEquals(RoutingFixture.NEARBY_UI.packet(other), packets[2])
        assertArrayEquals(RoutingFixture.TAKEOVER.packet(other), packets[3])
        assertArrayEquals(RoutingFixture.TAKEOVER.packet(third), packets[4])
    }

    @Test fun reverseIsOneReverseSequenceWithoutAnAdditionalNormalHijack() {
        val manager = manager(other, third)
        val packets = manager.createTakeoverPackets(self, true)!!
        assertEquals(4, packets.size)
        assertArrayEquals(owns(manager), packets[0])
        assertArrayEquals(RoutingFixture.STOPPED.packet(other, self), packets[1])
        assertArrayEquals(RoutingFixture.REVERSE.packet(other), packets[2])
        assertArrayEquals(RoutingFixture.REVERSE.packet(third), packets[3])
    }

    @Test fun malformedLocalAddressCannotProduceEvenAnOwnershipPacket() {
        assertNull(manager(other).createTakeoverPackets("invalid", false))
        assertNull(manager(other).createTakeoverPackets("", true))
    }

    @Test fun hostSnapshotNormalizesSkipsMalformedAndDeduplicatesWithoutTargetingSelf() {
        val manager = manager(self.lowercase(), "invalid", other.lowercase(), other, third)
        val packets = manager.createTakeoverPackets(self.lowercase(), false)!!
        assertEquals(5, packets.size)
        assertArrayEquals(RoutingFixture.TAKEOVER.packet(other), packets[3])
        assertArrayEquals(RoutingFixture.TAKEOVER.packet(third), packets[4])
        manager.resetDeviceState()
        assertEquals(5, packets.size)
        val next = manager.createTakeoverPackets(self, false)!!
        assertEquals(1, next.size)
        assertArrayEquals(owns(manager), next.single())
    }

    @Test fun noOtherHostDoesNotInventPrivateRoutingMessages() {
        val manager = manager(self.lowercase(), "invalid")
        for (reverse in listOf(true, false)) {
            val packets = manager.createTakeoverPackets(self, reverse)!!
            assertEquals(1, packets.size)
            assertArrayEquals(owns(manager), packets.single())
        }
    }

    @Test fun unicodeTrimAndCaseKeepCanonicalSourceAndFirstHostOrder() {
        val manager = manager(
            "\u001C${self.lowercase()}\u001F", "\u0085$third", "\u00A0${other.lowercase()}\u2007",
            "$other\t", "$third\u202F", "$third\uD800"
        )
        val packets = manager.createTakeoverPackets("\u001E${self.lowercase()}\u2007", false)!!
        assertEquals(5, packets.size)
        assertArrayEquals(owns(manager), packets[0])
        assertArrayEquals(RoutingFixture.STOPPED.packet(other, self), packets[1])
        assertArrayEquals(RoutingFixture.NEARBY_UI.packet(other), packets[2])
        assertArrayEquals(RoutingFixture.TAKEOVER.packet(other), packets[3])
        assertArrayEquals(RoutingFixture.TAKEOVER.packet(third), packets[4])
        assertNull(manager.createTakeoverPackets("\u0085$self", false))
    }

    @Test fun largeHostSnapshotsStayOrderedAndReturnedListRejectsMutation() {
        val hosts = List(530) { index ->
            val high = (index ushr 8).toString(16).padStart(2, '0')
            val low = (index and 0xff).toString(16).padStart(2, '0')
            "01:02:03:04:$high:$low"
        }
        val manager = manager(*(hosts + hosts.take(20).map { it.uppercase() }).toTypedArray())
        val frames = manager.createTakeoverPackets(self, true)!!
        assertEquals(hosts.size + 2, frames.size)
        for ((index, host) in hosts.withIndex()) {
            assertArrayEquals(RoutingFixture.REVERSE.packet(host), frames[index + 2])
        }
        assertThrows(UnsupportedOperationException::class.java) {
            (frames as MutableList<ByteArray>)[0] = byteArrayOf()
        }
    }
}
