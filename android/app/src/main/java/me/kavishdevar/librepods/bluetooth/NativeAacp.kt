package me.kavishdevar.librepods.bluetooth

internal object NativeAacp {
    init { System.loadLibrary("librepods_core") }

    const val SET_OWNERSHIP_TO_FALSE = 1
    const val REVERSE_BANNER_TAPPED = 2
    const val SHOW_NEARBY_UI = 4
    private val routingDeviceTypes = arrayOf("iPad", "Mac", "iPhone", "Linux", "Android")

    external fun encodeControlCommand(identifier: Byte, value: ByteArray, framed: Boolean): ByteArray

    /** Low byte is the identifier, followed by four value bytes and one length byte. */
    external fun decodeControlCommand(packet: ByteArray): Long

    external fun routingFlags(packet: ByteArray): Int

    /** Each reading packs unsigned component, level and status bytes, in that order. */
    external fun batteryReadings(packet: ByteArray): IntArray?

    /** Start and exclusive end offsets for the 11 information fields. */
    external fun informationRanges(packet: ByteArray): IntArray

    /** Validates the declared record count against the length of the packet. */
    external fun connectedDeviceCount(packet: ByteArray): Int

    /** Validates the reply and returns pairs of known key types and offsets. */
    external fun proximityKeyOffsets(packet: ByteArray): IntArray

    fun routingDeviceType(flags: Int): String? = routingDeviceTypes.getOrNull((flags ushr 3) - 1)
}
