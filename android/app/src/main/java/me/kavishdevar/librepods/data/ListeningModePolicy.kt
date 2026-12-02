package me.kavishdevar.librepods.data

/** An explicit device reply takes precedence over a cached preference. */
internal fun isOffListeningModeAllowed(deviceValue: ByteArray?, fallback: Boolean): Boolean =
    deviceValue?.firstOrNull()?.let { it == 0x01.toByte() } ?: fallback

/** A saved option only describes the peer that supplied or received that setting. */
internal fun ownedOffListeningMode(value: Boolean?, owner: String, selected: String): Boolean =
    value != false || matchingAirPodsAddress(owner, selected) == null

/** Canonical visual/cycle order, independent of the protocol's numeric mode ordering. */
internal fun availableListeningModes(capabilities: Set<Capability>?, allowOff: Boolean): List<Int> {
    if (capabilities == null || Capability.LISTENING_MODE !in capabilities) return emptyList()
    return NoiseControlMode.displayOrder.mapNotNull { mode ->
        when {
            mode == NoiseControlMode.OFF && !allowOff -> null
            mode == NoiseControlMode.ADAPTIVE && Capability.ADAPTIVE_AUDIO !in capabilities -> null
            else -> mode.wireValue
        }
    }
}

internal fun nextListeningMode(current: Int, available: List<Int>): Int? =
    if (available.isEmpty()) null else available[(available.indexOf(current) + 1) % available.size]

/** Settings send the low byte and persist the full signed value. */
internal fun toggleListeningModeMask(mask: Int, modeBit: Int): Int =
    NativeListeningModes.toggleMask(mask, modeBit)

/** Cycle the saved wire mask used by the legacy mode-change broadcast. */
internal fun nextListeningMode(currentMode: Int, configByte: Int, offModeEnabled: Boolean): Int =
    NativeListeningModes.nextMode(currentMode, configByte, offModeEnabled)

/** A cached model cannot authorize controls for a different selected device. */
internal fun ownedListeningCapabilities(model: String, owner: String, selected: String): Set<Capability>? {
    return ownedAirPodsModel(model, owner, selected)?.capabilities
}

internal object NativeListeningModes {
    init { System.loadLibrary("librepods_core") }

    const val SUPPORTS_LISTENING = 1
    const val SUPPORTS_ADAPTIVE = 2
    const val OFF_ALLOWED = 1 shl 16

    /** The low four nibbles contain mode values in display order, followed by the Off permission bit. */
    external fun resolveOwned(
        selected: String, modelOwner: String?, offOwner: String?, overrideOff: Int, deviceByte: Int, capabilities: Int,
    ): Int

    external fun toggleMask(mask: Int, modeBit: Int): Int
    external fun nextMode(currentMode: Int, configByte: Int, offModeEnabled: Boolean): Int
}
