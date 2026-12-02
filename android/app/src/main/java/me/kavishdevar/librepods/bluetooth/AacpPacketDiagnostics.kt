package me.kavishdevar.librepods.bluetooth

internal fun proximityKeysSummary(byteCount: Int): String =
    NativeAacpDiagnostics.keySummary(byteCount)

internal fun aacpDiagnosticPayload(packet: ByteArray, hexFormat: HexFormat): String =
    if (packet.getOrNull(4) == AACPManager.Companion.Opcodes.PROXIMITY_KEYS_RSP) {
        proximityKeysSummary(packet.size)
    } else {
        packet.toHexString(hexFormat)
    }

private const val STORED_AACP_PREFIX_LENGTH = 23

internal fun redactStoredAacpDiagnostic(entry: String): String {
    if (entry.length < STORED_AACP_PREFIX_LENGTH) return entry
    val prefix = entry.toCharArray(0, STORED_AACP_PREFIX_LENGTH)
    return NativeAacpDiagnostics.redactStored(prefix, entry.length) ?: entry
}

private object NativeAacpDiagnostics {
    init { System.loadLibrary("librepods_core") }

    external fun keySummary(byteCount: Int): String
    external fun redactStored(prefix: CharArray, entryLength: Int): String?
}
