package me.kavishdevar.librepods.core.bluetooth.aacp

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import me.kavishdevar.librepods.core.bluetooth.aacp.packet.*
import me.kavishdevar.librepods.core.bluetooth.aacp.types.ControlCommandIdentifier
import me.kavishdevar.librepods.core.bluetooth.aacp.types.MessageOpcode
import me.kavishdevar.librepods.core.devices.PacketDestination

internal fun isControlMessage(data: ByteArray): Boolean =
    data.size >= 6 && data[0] == 4.toByte() && data[1] == 0.toByte() &&
        data[2] == 4.toByte() && data[3] == 0.toByte() && data[5] == 0.toByte()

/** Receipts survive collector startup and trace resets. No outgoing traffic counts as a receipt. */
internal class ControlDiagnostics(private val now: () -> Long = System::currentTimeMillis) {
    private val first = MutableStateFlow<Long?>(null)
    val firstResponse = first.asStateFlow()
    private val entries = MutableStateFlow<List<AACPPacket>>(emptyList())
    val packets = entries.asStateFlow()
    private var enabled = false

    @Synchronized fun configure(enabled: Boolean) {
        this.enabled = enabled
        if (!enabled) clear()
    }

    @Synchronized fun clear() {
        entries.value = emptyList()
    }

    /** Only call after decoding the report. Raw, unknown and outgoing packets are never evidence. */
    @Synchronized fun record(packet: AACPPacket): Boolean {
        val received = packet.destination == PacketDestination.HOST &&
            (packet is BatteryInfoPacket || packet is ControlCommandPacket ||
                packet is EarDetectionResponsePacket || packet is InformationPacket)
        if (received && first.value == null) first.value = now()
        if (enabled) {
            val safe = when (packet) {
                is ControlCommandPacket -> packet.controlCommand.identifier in traceableCommands
                is BatteryInfoPacket -> packet.payload.size == 1 + packet.batteries.size * 5
                is EarDetectionResponsePacket -> true
                else -> false
            }
            append(if (safe) packet else PacketSummary(
                packet.opcode, packet.destination, packet.payload.size, packet.type, packet.service
            ))
        }
        return received
    }

    @Synchronized fun noteIncoming(opcode: Byte, size: Int) {
        if (!enabled) return
        val kind = MessageOpcode.fromByte(opcode)
        // Exclude high-rate streams entirely, including their sizes and timing.
        if (kind == MessageOpcode.BUDDY_COMMAND || kind == MessageOpcode.MICROPHONE_STREAM) return
        append(PacketSummary(kind, PacketDestination.HOST, size))
    }

    private fun append(packet: AACPPacket) {
        entries.value = entries.value.takeLast(255) + packet
    }

    private companion object {
        val traceableCommands = setOf(
            ControlCommandIdentifier.LISTENING_MODE,
            ControlCommandIdentifier.LISTENING_MODE_CONFIGS,
            ControlCommandIdentifier.ONE_BUD_ANC_MODE,
            ControlCommandIdentifier.ALLOW_OFF_OPTION,
            ControlCommandIdentifier.CONVERSATION_DETECT_CONFIG,
            ControlCommandIdentifier.EAR_DETECTION_CONFIG,
            ControlCommandIdentifier.CHIME_VOLUME,
            ControlCommandIdentifier.AUTO_ANC_STRENGTH
        )
    }
}
