package me.kavishdevar.librepods.core.bluetooth.aacp.packet

import me.kavishdevar.librepods.core.bluetooth.aacp.types.MagicKeyType
import me.kavishdevar.librepods.core.bluetooth.aacp.types.MessageOpcode
import me.kavishdevar.librepods.core.devices.PacketDestination

data class MagicKeyResponsePacket(
    val magicKeys: Map<MagicKeyType, ByteArray>,
    override val payload: ByteArray,
): AACPPacket {
    override val destination: PacketDestination = PacketDestination.HOST

    override val type: AACPPacketType = AACPPacketType.MESSAGE
    override val service: Byte = 0x04

    override val opcode = MessageOpcode.MAGIC_KEYS_RESPONSE

    companion object {
        fun parse(
            packet: ByteArray,
        ): MagicKeyResponsePacket {
            val payload = packet.copyOfRange(6, packet.size)
            require(payload.isNotEmpty())
            val keyCount = payload[0].toInt() and 0xff
            val keys = mutableMapOf<MagicKeyType, ByteArray>()
            var offset = 1
            for (index in 0 until keyCount) {
                // Firmware 9A348 can overstate the count at a complete record boundary.
                if (offset == payload.size && keys.isNotEmpty()) break
                require(offset + 4 <= payload.size) { "Incomplete proximity key header" }
                val type = MagicKeyType.entries.find { it.value == payload[offset] }
                val length = payload[offset + 2].toInt() and 0xff
                offset += 4
                require(offset + length <= payload.size) { "Incomplete proximity key data" }
                if (type != null) {
                    require(length == 16) { "Invalid proximity key record" }
                    keys[type] = payload.copyOfRange(offset, offset + length)
                }
                offset += length
            }

            return MagicKeyResponsePacket(keys, payload)
        }
    }
}
