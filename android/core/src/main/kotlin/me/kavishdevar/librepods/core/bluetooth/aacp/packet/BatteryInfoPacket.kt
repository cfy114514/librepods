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

            var offset = 0
            val batteryCount = payload[offset].toInt() and 0xff
            require(batteryCount in 1..4 && payload.size >= 1 + 5 * batteryCount) {
                "Invalid battery frame length"
            }
            val batteries = mutableSetOf<Battery>()
            offset += 1
            for (i in 0 until batteryCount) {
                val componentByte = payload[offset]
                val component = BatteryComponent.fromAirPodsByte(componentByte)
                val levelByte = payload[offset + 2]
                val level = levelByte.toInt() and 0xff
                val statusByte = payload[offset + 3]
                val status = BatteryStatus.fromAirPodsByte(statusByte)


                require(batteries.none { it.component == component }) { "Duplicate battery component" }
                require(level <= 100 || status == BatteryStatus.DISCONNECTED) { "Invalid battery level" }
                batteries.add(Battery(component, if (level <= 100) level else -1, status, BatterySource.AACP, System.currentTimeMillis()))
                offset += 5
            }

            return BatteryInfoPacket(batteries, payload)
        }
    }
}
