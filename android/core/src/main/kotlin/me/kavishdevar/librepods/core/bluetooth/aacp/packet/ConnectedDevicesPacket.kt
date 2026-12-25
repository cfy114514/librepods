package me.kavishdevar.librepods.core.bluetooth.aacp.packet

import me.kavishdevar.librepods.core.devices.AppleState
import me.kavishdevar.librepods.core.bluetooth.aacp.types.AudioSource
import me.kavishdevar.librepods.core.bluetooth.aacp.types.ConnectedDevice
import me.kavishdevar.librepods.core.bluetooth.aacp.types.MessageOpcode
import me.kavishdevar.librepods.core.bluetooth.MacAddress
import me.kavishdevar.librepods.core.devices.PacketDestination

data class ConnectedDevicesPacket(
    val connectedDevices: List<ConnectedDevice>,
    override val payload: ByteArray,
): AACPPacket {
    override val destination: PacketDestination = PacketDestination.HOST

    override val type: AACPPacketType = AACPPacketType.MESSAGE
    override val service: Byte = 0x04

    override val opcode = MessageOpcode.CONNECTED_DEVICES

    fun mergingTypes(previous: List<ConnectedDevice>): List<ConnectedDevice> {
        if (previous.isEmpty()) return connectedDevices
        val labels = previous.associate { it.macAddress to it.type }
        return connectedDevices.map { it.copy(type = labels[it.macAddress]) }
    }

    fun updatePeers(previous: AppleState): AppleState {
        val peers = mergingTypes(previous.connectedDevices)
        val source = previous.audioSource
        // A full report can retire an old source only if it was actually present before.
        // Startup may report audio before the initial list of peers.
        val left = previous.connectedDevices.any { it.macAddress == source.mac } &&
            peers.none { it.macAddress == source.mac }
        return previous.copy(connectedDevices = peers, audioSource = if (left) AudioSource.NONE else source)
    }

    companion object {
        fun parse(packet: ByteArray): ConnectedDevicesPacket {
            require(packet.size >= 9 && packet[4] == MessageOpcode.CONNECTED_DEVICES.value)
            val count = packet[8].toInt() and 0xff
            // A partial update cannot prove that a peer left. Reject it before publishing any row.
            require(packet.size >= 9 + count * 8) { "Truncated connected devices report" }
            val payload = packet.copyOfRange(6, packet.size)
            val devices = List(count) { i ->
                val offset = 3 + i * 8
                val address = MacAddress(payload.toHexString(offset, offset + 6, addressFormat))
                ConnectedDevice(address, payload[offset + 6], payload[offset + 7], null)
            }
            return ConnectedDevicesPacket(devices, payload)
        }
    }
}
