package me.kavishdevar.librepods.core.bluetooth.aacp

import me.kavishdevar.librepods.core.bluetooth.aacp.types.MessageOpcode

/**
 * One reader per socket. Only RTBuddy declares a reliable payload length. Keep the
 * socket boundary for other messages and never search their contents for headers.
 */
internal class ControlFrames(
    private val nowMillis: () -> Long,
    private val invalid: () -> Unit,
    private val receive: (ByteArray) -> Unit
) {
    private companion object {
        val PREFIX = byteArrayOf(4, 0, 4, 0, MessageOpcode.BUDDY_COMMAND.value, 0)
        const val HEADER = 12
        const val MAX_PAYLOAD = 16_384
        const val MAX_ASSEMBLY_MS = 2_000L

        fun expected(bytes: ByteArray, offset: Int) = HEADER +
            (bytes[offset + 10].toInt() and 255) + ((bytes[offset + 11].toInt() and 255) shl 8)
    }

    private var partial: ByteArray? = null
    private var used = 0
    private var started = 0L

    private fun discard() {
        partial = null
        used = 0
        invalid()
    }

    fun accept(bytes: ByteArray, count: Int) {
        require(count in 1..bytes.size)
        // A fresh control message wins over a truncated previous record. Never
        // let a dropped sensor fragment consume a later button or battery report.
        if (partial != null) {
            if (count >= PREFIX.size && isControlMessage(bytes)) discard()
            else if (nowMillis() - started !in 0L until MAX_ASSEMBLY_MS) return discard()
        }

        var offset = 0
        while (offset < count) {
            var frame = partial
            if (frame == null) {
                val available = count - offset
                if (!(0 until minOf(available, PREFIX.size)).all { bytes[offset + it] == PREFIX[it] }) {
                    val other = bytes.copyOfRange(offset, count)
                    if (offset == 0 || isControlMessage(other)) receive(other) else invalid()
                    return
                }
                val size = if (available < HEADER) HEADER else expected(bytes, offset)
                if (size > HEADER + MAX_PAYLOAD) return discard()
                if (available >= size) {
                    receive(bytes.copyOfRange(offset, offset + size))
                    offset += size
                    continue
                }
                frame = ByteArray(size)
                partial = frame
                started = nowMillis()
            }

            val copied = minOf(frame.size - used, count - offset)
            bytes.copyInto(frame, used, offset, offset + copied)
            used += copied
            offset += copied
            if (used < frame.size) return
            if (frame.size == HEADER) {
                if (!PREFIX.indices.all { frame[it] == PREFIX[it] }) return discard()
                val size = expected(frame, 0)
                if (size > HEADER + MAX_PAYLOAD) return discard()
                if (size > HEADER) {
                    partial = frame.copyOf(size)
                    continue
                }
            }
            partial = null
            used = 0
            receive(frame)
        }
    }
}
