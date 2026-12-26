package me.kavishdevar.librepods.core.bluetooth.aacp

import me.kavishdevar.librepods.core.bluetooth.aacp.packet.AACPPacket
import me.kavishdevar.librepods.core.bluetooth.aacp.packet.BatteryInfoPacket
import me.kavishdevar.librepods.core.bluetooth.aacp.packet.ControlCommandPacket
import me.kavishdevar.librepods.core.bluetooth.aacp.packet.EarDetectionResponsePacket
import me.kavishdevar.librepods.core.bluetooth.aacp.packet.PacketSummary
import me.kavishdevar.librepods.core.bluetooth.aacp.types.ControlCommandIdentifier
import java.util.RandomAccess

/** Only allowlisted, size-checked values may reach the diagnostic log or its view. */
class DiagnosticEntry(val id: Long, source: AACPPacket) {
    val packet: AACPPacket = when (source) {
        is PacketSummary -> source
        is ControlCommandPacket -> source.controlCommand.let { command ->
            if (command.identifier in traceableCommands && command.value.size in 1..4) {
                source.copy(controlCommand = command.copy(value = command.value.copyOf()))
            } else null
        }
        is BatteryInfoPacket -> source.takeIf {
            it.batteries.size in 1..4 && it.payload.size == 1 + it.batteries.size * 5
        }?.let { it.copy(batteries = it.batteries.toSet(), payload = it.payload.copyOf()) }
        is EarDetectionResponsePacket -> source.copy(componentStates = source.componentStates.toSet())
        else -> null
    } ?: PacketSummary(source.opcode, source.destination, source.payload.size, source.type, source.service)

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

private const val BLOCK = 16
private const val LIMIT = BLOCK * BLOCK

/**
 * A collector may still be rendering an older snapshot when the next report arrives.
 * Replace one block of references and the index, leaving old snapshots intact.
 */
internal class DiagnosticWindow private constructor(
    private val blocks: Array<Array<DiagnosticEntry?>?>,
    private val next: Int,
    override val size: Int
) : AbstractList<DiagnosticEntry>(), RandomAccess {
    constructor() : this(arrayOfNulls(BLOCK), 0, 0)

    override fun get(index: Int): DiagnosticEntry {
        if (index !in indices) throw IndexOutOfBoundsException("Index $index, size $size")
        val position = (next + LIMIT - size + index) % LIMIT
        return checkNotNull(blocks[position / BLOCK]?.get(position % BLOCK))
    }

    fun append(entry: DiagnosticEntry): DiagnosticWindow {
        val block = next / BLOCK
        val updated = blocks.copyOf()
        val segment = blocks[block]?.copyOf() ?: arrayOfNulls<DiagnosticEntry>(BLOCK)
        segment[next % BLOCK] = entry
        updated[block] = segment
        return DiagnosticWindow(updated, (next + 1) % LIMIT, minOf(size + 1, LIMIT))
    }
}
