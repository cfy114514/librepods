package me.kavishdevar.librepods.core.bluetooth.aacp.packet

import me.kavishdevar.librepods.bluetooth.NativeAacp
import me.kavishdevar.librepods.core.bluetooth.aacp.types.MessageOpcode
import me.kavishdevar.librepods.core.devices.PacketDestination

enum class RenameProblem { EMPTY, TOO_LONG, INVALID }

fun renameProblem(name: String): RenameProblem? {
    if (name.isBlank()) return RenameProblem.EMPTY
    return when (NativeAacp.validateRename(name)) {
        0 -> null
        1 -> RenameProblem.TOO_LONG
        else -> RenameProblem.INVALID
    }
}

data class RenamePacket(
    val name: String,
    override val destination: PacketDestination = PacketDestination.DEVICE,
): AACPPacket {
    override val type: AACPPacketType = AACPPacketType.MESSAGE
    override val service: Byte = 0x04

    override val opcode = MessageOpcode.RENAME

    init { require(renameProblem(name) == null) }

    override val rawPacket = NativeAacp.encodeRename(name)
    override val payload get() = rawPacket.copyOfRange(6, rawPacket.size)

    companion object {
        fun create(
            name: String,
            destination: PacketDestination = PacketDestination.DEVICE
        ): RenamePacket {
            return RenamePacket(
                name = name,
                destination = destination,
            )
        }
    }
}
