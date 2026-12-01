package me.kavishdevar.librepods.bluetooth

internal object NativeAtt {
    init { System.loadLibrary("librepods_core") }

    /** Null selects a read request. An empty array is a write with an empty value. */
    external fun encodeRequest(handle: Int, value: ByteArray?): ByteArray

    private external fun inspectFrame(frame: ByteArray, size: Int): Int

    fun frameHeader(frame: ByteArray, size: Int): AttFrameHeader = AttFrameHeader(inspectFrame(frame, size))
}

@JvmInline
internal value class AttFrameHeader(private val packed: Int) {
    private val kind: Int get() = packed ushr 24
    val truncatedNotification: Boolean get() = kind == 3
    val notificationHandle: Int get() = if (kind == 2) (packed ushr 8) and 0xffff else -1

    fun matchesReply(opcode: Byte, requestOpcode: Byte?): Boolean =
        packed >= 0 && (packed.toByte() == opcode || kind == 1 && (packed ushr 8).toByte() == requestOpcode)
}
