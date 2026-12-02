package me.kavishdevar.librepods.bluetooth

internal object NativeAacp {
    init { System.loadLibrary("librepods_core") }

    const val SET_OWNERSHIP_TO_FALSE = 1
    const val REVERSE_BANNER_TAPPED = 2
    const val SHOW_NEARBY_UI = 4
    const val INVALID_HEADER = -1L
    const val SHORT_HEADER = -2L
    const val TRUNCATED_PAYLOAD = -3L
    private const val HEX_DIGITS = "0123456789ABCDEF"
    private val routingDeviceTypes = arrayOf("iPad", "Mac", "iPhone", "Linux", "Android")

    /** Returns a negative framing error, or the opcode byte followed by any packed control command. */
    external fun inspectFrame(packet: ByteArray): Long

    external fun encodeControlCommand(identifier: Byte, value: ByteArray, framed: Boolean): ByteArray

    /** Low byte is the identifier, followed by four value bytes and one length byte. */
    external fun decodeControlCommand(packet: ByteArray): Long

    external fun handshakePacket(): ByteArray
    external fun encodeStartupRequest(opcode: Byte, keyMask: Byte, framed: Boolean): ByteArray
    external fun encodeRename(name: String, framed: Boolean): ByteArray
    external fun encodeRoutingRequest(request: Int, target: String, source: String?, framed: Boolean): ByteArray

    /** Each returns the sender address in the low six bytes and event metadata above it. */
    external fun decodeRoutingReply(packet: ByteArray): Long
    external fun decodeAudioSource(packet: ByteArray): Long

    /** Low byte is the press event, followed by the bud identifier. */
    external fun decodeStemPress(packet: ByteArray): Int

    private external fun decodeEarDetection(packet: ByteArray): Int
    fun readEarDetection(packet: ByteArray): EarDetectionReading = EarDetectionReading(decodeEarDetection(packet))

    /** Returns the unsigned level or -1 for a packet outside the supported format. */
    external fun decodeConversationAwareness(packet: ByteArray): Int

    /** Writes three unsigned component, level and status triples in wire order, or returns false for a wrong-sized packet. */
    external fun decodeBatteryReadings(packet: ByteArray, readings: IntArray): Boolean

    /** Start and exclusive end offsets for the 11 information fields. */
    external fun informationRanges(packet: ByteArray): IntArray

    /** Each record packs the address in the low six bytes, followed by info1 and info2. */
    external fun decodeConnectedDevices(packet: ByteArray): LongArray

    /** Low word first, with positive offsets for IRK, negative for ENC_KEY and zero for an absent key. */
    external fun proximityKeyOffsets(packet: ByteArray): Long

    fun senderMetadata(sender: Long): Byte = (sender ushr 48).toByte()

    fun senderAddress(sender: Long): String = buildString(17) {
        for (index in 5 downTo 0) {
            if (index != 5) append(':')
            val octet = (sender ushr (8 * index)).toInt() and 255
            append(HEX_DIGITS[octet ushr 4])
            append(HEX_DIGITS[octet and 15])
        }
    }

    fun routingDeviceType(flags: Int): String? = routingDeviceTypes.getOrNull((flags ushr 3) - 1)
}

@JvmInline
internal value class EarDetectionReading(private val decoded: Int) {
    val isValid: Boolean get() = decoded >= 0
    val hasStandardStatus: Boolean get() = isValid && decoded and (1 shl 18) != 0
    val left: Byte get() = decoded.toByte()
    val right: Byte get() = (decoded ushr 8).toByte()
    val wornCount: Int get() = (decoded ushr 16) and 3
}
