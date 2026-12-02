package me.kavishdevar.librepods.bluetooth

internal object NativeAtt {
    init { System.loadLibrary("librepods_core") }

    /** Null selects a read request. An empty array is a write with an empty value. */
    external fun encodeRequest(handle: Int, value: ByteArray?): ByteArray

    private external fun routeFrame(frame: ByteArray, size: Int): Int

    fun route(frame: ByteArray, size: Int): AttFrameRoute = AttFrameRoute(routeFrame(frame, size))
}

private const val REPLY_BASE = 0x100

/** Rust routes a notification by its supported handle and retains the headers of matching candidates. */
@JvmInline
internal value class AttFrameRoute(private val code: Int) {
    val isReply: Boolean get() = code >= REPLY_BASE
    val truncatedNotification: Boolean get() = code == -2
    val notificationHandle: Int get() = if (code in 0 until REPLY_BASE) code else -1

    fun matchesReply(opcode: Byte, requestOpcode: Byte?): Boolean {
        if (!isReply) return false
        val header = code - REPLY_BASE
        return header.toByte() == opcode || header ushr 24 == 1 && (header ushr 8).toByte() == requestOpcode
    }
}
