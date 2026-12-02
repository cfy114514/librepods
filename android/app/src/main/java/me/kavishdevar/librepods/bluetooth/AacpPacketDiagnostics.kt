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
    val length = entry.length
    if (length < STORED_AACP_PREFIX_LENGTH) return entry
    return NativeAacpDiagnostics.redactStoredEntry(entry, length) ?: entry
}

private object NativeAacpDiagnostics {
    init { System.loadLibrary("librepods_core") }

    external fun keySummary(byteCount: Int): String
    external fun redactStoredEntry(entry: String, length: Int): String?
}
