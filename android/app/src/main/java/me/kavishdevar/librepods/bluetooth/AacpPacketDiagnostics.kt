package me.kavishdevar.librepods.bluetooth

internal fun proximityKeysSummary(byteCount: Int): String =
    "Proximity key response ($byteCount bytes, payload hidden)"

internal fun aacpDiagnosticPayload(packet: ByteArray, hexFormat: HexFormat): String =
    if (packet.getOrNull(4) == AACPManager.Companion.Opcodes.PROXIMITY_KEYS_RSP) {
        proximityKeysSummary(packet.size)
    } else {
        packet.toHexString(hexFormat)
    }
