package me.kavishdevar.librepods.core.bluetooth.aacp

import me.kavishdevar.librepods.core.bluetooth.aacp.types.MessageOpcode

/** Conversation notifications are independent of noise-control mode changes. */
object ConversationLevel {
    internal fun decode(packet: ByteArray): Int? {
        if (packet.size != 10 || !isControlMessage(packet) ||
            packet[4] != MessageOpcode.CONVERSATION_AWARENESS.value ||
            packet[6].toInt() != 2 || packet[7].toInt() != 0) return null
        // The report flag can be 0x01 or 0x81. A different subtype is not a speech event.
        if ((packet[8].toInt() and 0x7f) != 1) return null
        return packet[9].toInt() and 0xff
    }

    fun speaking(level: Int) = level == 1 || level == 2

    // Some sessions end with 0x03 alone. Zero also ends a local adjustment when disabled.
    fun finished(level: Int) = level == 0 || level == 3 || level in 6..9
}
