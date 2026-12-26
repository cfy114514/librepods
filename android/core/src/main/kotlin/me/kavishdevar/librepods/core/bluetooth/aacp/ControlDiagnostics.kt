package me.kavishdevar.librepods.core.bluetooth.aacp

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import me.kavishdevar.librepods.core.bluetooth.aacp.packet.*
import me.kavishdevar.librepods.core.bluetooth.aacp.types.MessageOpcode
import me.kavishdevar.librepods.core.devices.PacketDestination

internal fun isControlMessage(data: ByteArray): Boolean =
    data.size >= 6 && data[0] == 4.toByte() && data[1] == 0.toByte() &&
        data[2] == 4.toByte() && data[3] == 0.toByte() && data[5] == 0.toByte()

/** Receipts survive collector startup and trace resets. No outgoing traffic counts as a receipt. */
internal class ControlDiagnostics(private val now: () -> Long = System::currentTimeMillis) {
    private val first = MutableStateFlow<Long?>(null)
    val firstResponse = first.asStateFlow()
    private var nextId = 0L
    private val entries = MutableStateFlow(DiagnosticWindow())
    val packets: StateFlow<List<DiagnosticEntry>> = entries.asStateFlow()
    private var enabled = false

    @Synchronized fun configure(enabled: Boolean) {
        this.enabled = enabled
        if (!enabled) clear()
    }

    @Synchronized fun clear() {
        entries.value = DiagnosticWindow()
    }

    /** Only call after decoding the report. Raw, unknown and outgoing packets are never evidence. */
    @Synchronized fun record(packet: AACPPacket): Boolean {
        val received = packet.destination == PacketDestination.HOST &&
            (packet is BatteryInfoPacket || packet is ControlCommandPacket ||
                packet is EarDetectionResponsePacket || packet is InformationPacket)
        if (received && first.value == null) first.value = now()
        if (enabled && packet.opcode != MessageOpcode.MICROPHONE_STREAM && packet.opcode != MessageOpcode.BUDDY_COMMAND) {
            append(packet)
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
        entries.value = entries.value.append(DiagnosticEntry(nextId++, packet))
    }
}
