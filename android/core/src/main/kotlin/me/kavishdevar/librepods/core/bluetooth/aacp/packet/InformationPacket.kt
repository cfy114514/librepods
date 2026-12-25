package me.kavishdevar.librepods.core.bluetooth.aacp.packet

import me.kavishdevar.librepods.core.bluetooth.aacp.isControlMessage
import me.kavishdevar.librepods.core.bluetooth.aacp.types.MessageOpcode
import me.kavishdevar.librepods.core.devices.AirPodsModel
import me.kavishdevar.librepods.core.devices.AirPodsSpecs
import me.kavishdevar.librepods.core.devices.AppleMetadata
import me.kavishdevar.librepods.core.devices.PacketDestination

data class InformationPacket(
    val metadata: AppleMetadata,
    override val payload: ByteArray
): AACPPacket {
    override val destination: PacketDestination = PacketDestination.HOST
    override val type: AACPPacketType = AACPPacketType.MESSAGE
    override val service: Byte = 0x04
    override val opcode = MessageOpcode.INFORMATION

    /** A short repeat can omit firmware and serials. Colour comes from the BLE advertiser. */
    internal fun applyTo(previous: AppleMetadata): AppleMetadata {
        val next = metadata.copy(color = previous.color)
        if (next.modelNumber != previous.modelNumber ||
            (next.serialNumber.isNotEmpty() && previous.serialNumber.isNotEmpty() &&
                next.serialNumber != previous.serialNumber)) return next
        return next.copy(
            manufacturer = next.manufacturer.ifBlank { previous.manufacturer },
            serialNumber = next.serialNumber.ifBlank { previous.serialNumber },
            leftSerialNumber = next.leftSerialNumber.ifBlank { previous.leftSerialNumber },
            rightSerialNumber = next.rightSerialNumber.ifBlank { previous.rightSerialNumber },
            version1 = next.version1.ifBlank { previous.version1 },
            version2 = next.version2.ifBlank { previous.version2 },
            version3 = next.version3.ifBlank { previous.version3 },
            hardwareRevision = next.hardwareRevision.ifBlank { previous.hardwareRevision },
            updaterIdentifier = next.updaterIdentifier.ifBlank { previous.updaterIdentifier }
        )
    }

    companion object {
        private val modelNumber = Regex("A[0-9]{4}")

        fun parse(packet: ByteArray): InformationPacket {
            require(isControlMessage(packet) && packet[4] == MessageOpcode.INFORMATION.value) {
                "Invalid information header"
            }
            val payload = packet.copyOfRange(6, packet.size)
            // Some hosts include a binary prefix or a second service header. Find the
            // adjacent UTF-8 name and model without assuming a fixed number of prefix fields.
            val fields = mutableListOf<String>()
            var cursor = 0
            while (cursor < payload.size && fields.size < 24) {
                if (payload[cursor] == 0.toByte()) {
                    cursor++
                    continue
                }
                val start = cursor
                while (cursor < payload.size && payload[cursor] != 0.toByte()) cursor++
                val value = payload.decodeToString(start, cursor)
                fields += value.takeUnless { it.any(Char::isISOControl) || '\uFFFD' in it }.orEmpty()
            }
            val candidates = (1 until minOf(fields.size, 12)).filter {
                fields[it - 1].isNotBlank() && modelNumber.matches(fields[it])
            }
            // A user may give their device another model number as its name.
            val index = candidates.singleOrNull { fields.getOrNull(it + 1) == "Apple Inc." }
                ?: candidates.singleOrNull()
            require(index != null) { "Missing or ambiguous device identity" }
            val model = AirPodsModel.fromModelNumber(fields[index])
            fun field(offset: Int) = fields.getOrNull(index + offset).orEmpty()
            return InformationPacket(
                metadata = AppleMetadata(
                    name = field(-1),
                    model = model,
                    modelName = AirPodsSpecs.getSpec(model).displayName,
                    modelNumber = field(0),
                    manufacturer = field(1),
                    serialNumber = field(2),
                    version1 = field(3),
                    version2 = field(4),
                    hardwareRevision = field(5),
                    updaterIdentifier = field(6),
                    leftSerialNumber = field(7),
                    rightSerialNumber = field(8),
                    version3 = field(9)
                ),
                payload = payload
            )
        }
    }
}
