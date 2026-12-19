package me.kavishdevar.librepods.services

import me.kavishdevar.librepods.bluetooth.aacpDiagnosticPayload
import me.kavishdevar.librepods.bluetooth.redactStoredAacpDiagnostic

/** Reuse text for the last identical packet. Callers serialize access with their history. */
internal class PacketLogFormatter(private val maximumMemoizedPacketBytes: Int = 1024) {
    companion object {
        fun redactStoredEntry(entry: String): String = redactStoredAacpDiagnostic(entry)
    }

    private val hexFormat = HexFormat { upperCase = true; bytes.byteSeparator = " " }
    private var previousPayload: String? = null
    private var previousSource: String? = null
    var received: String = ""
        private set
    var entry: String = ""
        private set

    init { require(maximumMemoizedPacketBytes > 0) }

    fun format(packet: ByteArray, source: String) {
        val payload = aacpDiagnosticPayload(packet, hexFormat)
        if (previousSource == source && previousPayload == payload) return
        received = "Data received: $payload"
        entry = "$source: $payload"
        if (packet.size <= maximumMemoizedPacketBytes) {
            previousPayload = payload
            previousSource = source
        } else clearIdentity()
    }

    private fun clearIdentity() {
        previousPayload = null
        previousSource = null
    }

    fun clear() {
        clearIdentity()
        received = ""
        entry = ""
    }
}
