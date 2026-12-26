package me.kavishdevar.librepods.core.bluetooth.aacp.packet

import me.kavishdevar.librepods.core.bluetooth.aacp.types.MessageOpcode
import me.kavishdevar.librepods.core.bluetooth.aacp.types.Opcode
import me.kavishdevar.librepods.core.devices.Battery
import me.kavishdevar.librepods.core.devices.BatteryComponent
import me.kavishdevar.librepods.core.devices.BatterySource
import me.kavishdevar.librepods.core.devices.BatteryStatus
import me.kavishdevar.librepods.core.devices.PacketDestination

data class BatteryInfoPacket(
    val batteries: Set<Battery>,
    override val payload: ByteArray,
    internal val isCompleteReport: Boolean,
): AACPPacket {
    override val destination: PacketDestination = PacketDestination.HOST

    override val type: AACPPacketType = AACPPacketType.MESSAGE
    override val service: Byte = 0x04

    override val opcode: Opcode = MessageOpcode.BATTERY_INFO

    companion object {
        private const val ENTRY_BYTES = 5

        fun parse(
            packet: ByteArray,
        ): BatteryInfoPacket {
            require(packet.size >= 7) { "Missing battery count" }
            val count = packet[6].toInt() and 0xff
            val expected = 1 + ENTRY_BYTES * count
            require(count in 1..BatteryComponent.entries.size && packet.size - 6 >= expected) {
                "Invalid battery frame length"
            }
            val payload = packet.copyOfRange(6, packet.size)

            val observedAt = System.currentTimeMillis()
            val batteries = mutableSetOf<Battery>()
            repeat(count) { index ->
                val offset = 1 + ENTRY_BYTES * index
                val component = BatteryComponent.fromAirPodsByte(payload[offset])
                val level = payload[offset + 2].toInt() and 0xff
                val status = BatteryStatus.fromAirPodsByte(payload[offset + 3])
                require(batteries.none { it.component == component }) { "Duplicate battery component" }
                // Keep a missing row for the disconnect/session state machine. Do not
                // discard independent readings, even for undocumented placeholder bytes.
                batteries.add(Battery(component, if (level <= 100) level else -1, status, BatterySource.AACP, observedAt))
            }

            // A session sample must be a complete, unextended report from one device.
            // A partial earbud/case update still belongs in the normal battery display.
            val headset = batteries.any { it.component == BatteryComponent.HEADSET }
            val complete = packet[5].toInt() == 0 && payload.size == expected &&
                (if (headset) count == 1 else count == 3)
            return BatteryInfoPacket(batteries, payload, complete)
        }
    }
}
