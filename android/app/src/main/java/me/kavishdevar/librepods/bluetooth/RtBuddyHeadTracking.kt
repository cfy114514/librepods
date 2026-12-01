package me.kavishdevar.librepods.bluetooth

/** SensorDataWX uses protobuf lengths/varints; absolute AACP byte offsets are not stable. */
internal object RtBuddyHeadTracking {
    data class Report(val discoveredService: Int?, val motion: HeadTrackingMotion?)

    init { System.loadLibrary("librepods_core") }
    private const val MOTION_PRESENT = 1 shl 8
    private val decoded = ThreadLocal.withInitial { IntArray(6) }
    private external fun decodeEnvelope(frame: ByteArray, payloadSize: Int, output: IntArray): Int
    private external fun encodeSetting(service: Int, enabled: Boolean, request: ByteArray): ByteArray

    fun complete(packet: ByteArray, size: Int = packet.size): Boolean = size in 12..packet.size &&
        AACPManager.hasExpectedHeader(packet) && packet[4] == 0x17.toByte() && packet[5] == 0.toByte() &&
        ((packet[10].toInt() and 255) or ((packet[11].toInt() and 255) shl 8)) == size - 12

    fun parse(packet: ByteArray): Report? =
        if (complete(packet)) parseComplete(packet, packet.size) else null

    /** Parses an already length-checked frame, which may be in a larger socket buffer. */
    fun parseComplete(packet: ByteArray, size: Int): Report? {
        if (packet[6] != 0.toByte() || packet[7] != 0.toByte() ||
            packet[8] != 0x10.toByte() || packet[9] != 0.toByte()) return null
        val values = checkNotNull(decoded.get())
        val result = decodeEnvelope(packet, size - 12, values)
        if (result < 0) return null
        val motion = if (result and MOTION_PRESENT != 0)
            HeadTrackingMotion(values[0], values[1], values[2], values[3], values[4], values[5]) else null
        return Report((result and 0xff).takeIf { it != 0 }, motion)
    }

    fun discoveryPacket(): ByteArray = byteArrayOf(4, 0, 4, 0, 0x17, 0, 0, 0, 0x10, 0, 4, 0, 8, 1, 0x22, 0)

    fun settingPacket(service: Int, enabled: Boolean): ByteArray =
        byteArrayOf(4, 0, 4, 0) + settingData(service, enabled, request = byteArrayOf(8, 1))

    /** The legacy firmware variants use the same sensor setting with different request prefixes. */
    fun settingData(service: Int, enabled: Boolean, request: ByteArray): ByteArray {
        require(service in 1..255)
        return encodeSetting(service, enabled, request)
    }
}
