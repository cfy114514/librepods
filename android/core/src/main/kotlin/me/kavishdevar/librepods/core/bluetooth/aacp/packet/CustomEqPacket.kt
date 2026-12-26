package me.kavishdevar.librepods.core.bluetooth.aacp.packet

import me.kavishdevar.librepods.core.bluetooth.aacp.isControlMessage
import me.kavishdevar.librepods.core.bluetooth.aacp.types.CustomEq
import me.kavishdevar.librepods.core.bluetooth.aacp.types.MessageOpcode
import me.kavishdevar.librepods.core.devices.PacketDestination

data class CustomEqPacket(
    val customEq: CustomEq,
    override val destination: PacketDestination
) : AACPPacket {
    override val type: AACPPacketType = AACPPacketType.MESSAGE
    override val service: Byte = 0x04

    override val opcode = MessageOpcode.CUSTOM_EQ

    override val payload: ByteArray get() = customEq.toAACPPayload()

    companion object {
        fun parse(
            packet: ByteArray,
            destination: PacketDestination = PacketDestination.HOST
        ): CustomEqPacket {
            require(packet.size >= 13 && isControlMessage(packet) && packet[4] == MessageOpcode.CUSTOM_EQ.value) {
                "Expected a complete custom EQ frame"
            }
            // Only settings have length five (little-endian) and subtype one.
            // Tolerate trailing bytes, as in the legacy codec.
            require(packet[6] == 5.toByte() && packet[7] == 0.toByte() && packet[8] == 1.toByte()) {
                "Expected a custom EQ settings report"
            }
            val eq = CustomEq(packet[9].toInt(), packet[10].toInt(), packet[11].toInt(), packet[12].toInt())
            return CustomEqPacket(eq, destination)
        }

        fun create(
            customEq: CustomEq,
            destination: PacketDestination = PacketDestination.DEVICE
        ): CustomEqPacket = CustomEqPacket(customEq, destination)
    }
}
