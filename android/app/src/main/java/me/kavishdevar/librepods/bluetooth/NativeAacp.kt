package me.kavishdevar.librepods.bluetooth

internal object NativeAacp {
    init { System.loadLibrary("librepods_core") }

    const val SET_OWNERSHIP_TO_FALSE = 1
    const val REVERSE_BANNER_TAPPED = 2
    const val SHOW_NEARBY_UI = 4
    const val INVALID_HEADER = -1L
    const val SHORT_HEADER = -2L
    const val TRUNCATED_PAYLOAD = -3L
    const val BATTERY_INFO_SIZE = 22
    const val HEADPHONE_WRONG_SIZE = 1
    const val HEADPHONE_WRONG_IDENTIFIER = 2
    const val INVALID_STEM_PRESS_SIZE = 0x10000
    const val VALID_RENAME = 0
    const val RENAME_TOO_LONG = 1
    private const val HEX_DIGITS = "0123456789ABCDEF"
    private val routingDeviceTypes = arrayOf("iPad", "Mac", "iPhone", "Linux", "Android")

    /** A framing error constant, or an opcode with packed fields. Signed audio metadata may set the high bit. */
    external fun inspectFrame(packet: ByteArray): Long

    external fun encodeControlCommand(identifier: Byte, value: ByteArray): ByteArray

    external fun interactiveControlIdentifiers(): ByteArray
    external fun isInteractiveControlValue(identifier: Byte, value: Byte): Boolean

    /** Low byte is the identifier, followed by four value bytes and one length byte. */
    external fun decodeControlCommand(packet: ByteArray): Long

    external fun encodeStartupRequest(opcode: Byte, keyMask: Byte): ByteArray

    /** Validates the wire name after the caller has checked whether it is blank. */
    external fun validateRename(name: String): Int
    external fun encodeRename(name: String): ByteArray
    external fun encodeRoutingRequest(request: Int, target: String, source: String?): ByteArray
    external fun encodeNewRoutingDevice(source: String, target: String): Array<ByteArray>?

    /** Routes to the first valid nonlocal host using the uppercase source and trimmed host strings. */
    external fun encodeMediaInformation(source: String, hosts: Array<String>, streaming: Boolean): ByteArray?

    /** The source is normalized to uppercase, and host strings are trimmed by the caller. */
    external fun encodeTakeoverBatch(source: String, hosts: Array<String>, reverse: Boolean): Array<ByteArray>?

    /** Returns the sender address in the low six bytes and event metadata above it. */
    external fun decodeAudioSource(packet: ByteArray): Long

    /** Low byte is the press event, followed by the bud identifier. */
    external fun decodeStemPress(packet: ByteArray): Int

    /** Writes three unsigned component, level and status triples in wire order, or returns false for a wrong-sized packet. */
    external fun decodeBatteryReadings(packet: ByteArray, readings: IntArray): Boolean

    /** Inspects an exact-sized battery frame and fills its readings only if the outer header is valid. */
    external fun inspectBatteryFrame(packet: ByteArray, readings: IntArray): Long

    /** The 11 information fields in wire order, with empty strings for absent fields. */
    external fun informationFields(packet: ByteArray): Array<String>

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
internal value class ConversationAwarenessReading(private val encoded: Int) {
    val level: Int get() = (encoded and 0x1ff) - 1

    /** A null phase keeps the most recent observed speech state. */
    val desiredSpeaking: Boolean? get() = when (encoded ushr 9) {
        1 -> true
        2 -> false
        else -> null
    }
}

@JvmInline
internal value class EarDetectionReading(private val decoded: Int) {
    val isValid: Boolean get() = decoded >= 0
    val hasStandardStatus: Boolean get() = isValid && decoded and (1 shl 18) != 0
    val left: Byte get() = decoded.toByte()
    val right: Byte get() = (decoded ushr 8).toByte()
    val wornCount: Int get() = (decoded ushr 16) and 3

    fun playbackPlan(previousWorn: Int): EarPlaybackPlan =
        EarPlaybackPlan((decoded ushr (19 + 4 * previousWorn)) and 0xF)
}

@JvmInline
internal value class EarPlaybackPlan(private val flags: Int) {
    val restore: Boolean get() = flags and 1 != 0
    val forcePause: Boolean get() = flags and 2 != 0
    val play: Boolean get() = flags and 4 != 0
    val pause: Boolean get() = flags and 8 != 0
}
