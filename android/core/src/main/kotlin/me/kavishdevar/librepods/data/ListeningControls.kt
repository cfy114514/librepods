package me.kavishdevar.librepods.data

import me.kavishdevar.librepods.core.bluetooth.MacAddress
import me.kavishdevar.librepods.core.bluetooth.aacp.types.ControlCommandIdentifier
import me.kavishdevar.librepods.core.devices.AirPodsSpecs
import me.kavishdevar.librepods.core.devices.AppleMetadata
import me.kavishdevar.librepods.core.devices.AppleState
import me.kavishdevar.librepods.core.devices.BaseCapability
import me.kavishdevar.librepods.core.devices.ComponentStatus

/** Display order differs from the wire values. Off requires the device's explicit permission. */
fun availableListeningModes(capabilities: Set<BaseCapability>, allowOff: Boolean) = buildList {
    if (BaseCapability.LISTENING_MODE !in capabilities) return@buildList
    if (allowOff) add(1)
    add(3)
    if (BaseCapability.ADAPTIVE_AUDIO in capabilities) add(4)
    add(2)
}

/** One snapshot shared by the tile, notification, island and widgets. */
data class ListeningTarget(
    val address: MacAddress,
    val sessionId: Long,
    val name: String,
    val inEar: Boolean,
    val modes: List<Int>,
    val current: Int?
) {
    /** The long-press mask can narrow the available modes, never add unsupported ones. */
    fun next(mask: Int? = null): Int? {
        val cycle = if (mask == null) modes else modes.filter { mask and (1 shl (it - 1)) != 0 }
        if (cycle.isEmpty()) return null
        val index = current?.let(cycle::indexOf) ?: -1
        return cycle[(index + 1) % cycle.size]
    }
}

fun listeningTarget(
    address: MacAddress,
    sessionId: Long,
    metadata: AppleMetadata,
    state: AppleState
): ListeningTarget {
    val allowOff = state.controlStates[ControlCommandIdentifier.ALLOW_OFF_OPTION]?.firstOrNull() == 1.toByte()
    val modes = availableListeningModes(AirPodsSpecs.getSpec(metadata.model).baseCapabilities, allowOff)
    return ListeningTarget(
        address, sessionId, metadata.name,
        state.componentState.any { it.status == ComponentStatus.IN_EAR },
        modes,
        // A cached Adaptive value can predate model identification. Off is a valid
        // reported state even if the device no longer allows selecting it.
        state.controlStates[ControlCommandIdentifier.LISTENING_MODE]?.firstOrNull()?.toInt()?.takeIf {
            it in modes || (it == 1 && modes.isNotEmpty())
        }
    )
}

/** A tile cannot offer a picker inline. If the active pair is ambiguous, open the device list. */
fun Collection<ListeningTarget>.tileTarget(): ListeningTarget? {
    val supported = filter { it.modes.isNotEmpty() }
    return supported.singleOrNull() ?: supported.singleOrNull { it.inEar }
}

/** The long-press mask must keep at least two available modes. Preserve unrelated bits. */
internal fun toggledListeningMask(mask: Int, bit: Int, modes: List<Int>): Int? {
    val allowed = modes.fold(0) { bits, mode -> bits or (1 shl (mode - 1)) }
    if (bit.countOneBits() != 1 || allowed and bit == 0) return null
    val changed = mask xor bit
    return changed.takeIf { (it and allowed).countOneBits() >= 2 }
}
