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
        fun parse(
            packet: ByteArray,
        ): BatteryInfoPacket {
            require(packet.size >= 7) { "Missing battery count" }
            val payload = packet.copyOfRange(6, packet.size)

            val count = payload[0].toInt() and 0xff
            require(count in 1..4 && payload.size >= 1 + 5 * count) { "Invalid battery frame length" }

            val observedAt = System.currentTimeMillis()
            val batteries = mutableSetOf<Battery>()
            repeat(count) { index ->
                val offset = 1 + 5 * index
                val component = BatteryComponent.fromAirPodsByte(payload[offset])
                val level = payload[offset + 2].toInt() and 0xff
                val status = BatteryStatus.fromAirPodsByte(payload[offset + 3])
                require(batteries.none { it.component == component }) { "Duplicate battery component" }
                // A missing level for one component must not discard readings for the others.
                require(level <= 100 || level == 0x7f || level == 0xff || status == BatteryStatus.DISCONNECTED) {
                    "Invalid battery level"
                }
                batteries.add(Battery(component, if (level <= 100) level else -1, status, BatterySource.AACP, observedAt))
            }

            // A session sample must be a complete, unextended report from one device.
            // A partial earbud/case update still belongs in the normal battery display.
            val headset = batteries.any { it.component == BatteryComponent.HEADSET }
            val complete = packet[5].toInt() == 0 && payload.size == 1 + 5 * count &&
                (if (headset) count == 1 else count == 3)
            return BatteryInfoPacket(batteries, payload, complete)
        }
    }
}
