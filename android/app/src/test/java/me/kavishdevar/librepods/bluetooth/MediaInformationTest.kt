package me.kavishdevar.librepods.bluetooth

import org.junit.Assert.*
import org.junit.Test

class MediaInformationTest {
    private val self = "AA:BB:CC:DD:EE:FF"
    private val other = "10:20:30:40:50:60"
    private fun manager(vararg peers: String) = AACPManager().apply {
        // Exercise the packet factory with the same host snapshot the parser publishes.
        javaClass.getDeclaredField("connectedDevices").apply { isAccessible = true }.set(this,
            peers.map { AACPManager.Companion.ConnectedDevice(it, 0, 0, null) })
    }

    @Test fun normalizedSelfIsNeverChosenAsTheTargetHost() {
        val manager = manager(self.lowercase(), other)
        assertArrayEquals(RoutingFixture.PLAYING.packet(other, self),
            manager.createMediaInformationData(self.lowercase(), true))
    }

    @Test fun noOtherHostOrInvalidLocalAddressCannotProducePacket() {
        assertNull(manager().createMediaInformationData(self, true))
        assertNull(manager(self.lowercase()).createMediaInformationData(self, true))
        assertNull(manager(other).createMediaInformationData("invalid", true))
    }

    @Test fun malformedHostIsSkippedWithoutCrashingOrAddressingSelf() {
        val manager = manager("invalid", self, other.lowercase())
        assertArrayEquals(RoutingFixture.STOPPED.packet(other, self),
            manager.createMediaInformationData(self, false))
    }

    @Test fun changingStreamingStateKeepsExistingWireFormatAndFreshSnapshot() {
        val manager = manager(other)
        val playing = manager.createMediaInformationData(self, true)!!
        val stopped = manager.createMediaInformationData(self, false)!!
        assertFalse(playing.contentEquals(stopped))
        assertArrayEquals(RoutingFixture.STOPPED.packet(other, self), stopped)
        manager.resetDeviceState()
        assertNull(manager.createMediaInformationData(self, true))
    }

    @Test fun firstValidHostUsesJvmTrimAndKeepsUppercaseSourceBytes() {
        val later = "11:22:33:44:55:66"
        val manager = manager(
            "\u0085$later", "\u001C${self.lowercase()}\u001F", "\u2007${other.lowercase()}\u00A0",
            "$later\u202F", "$other\uD800"
        )
        val source = "\u001E${self.lowercase()}\u2007"
        assertArrayEquals(RoutingFixture.PLAYING.packet(other, self), manager.createMediaInformationData(source, true))
        assertArrayEquals(RoutingFixture.STOPPED.packet(other, self), manager.createMediaInformationData(source, false))
        assertNull(manager.createMediaInformationData("\u0085$self", false))
    }
}
