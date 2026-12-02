package me.kavishdevar.librepods.bluetooth

/** SensorDataWX uses protobuf lengths/varints; absolute AACP byte offsets are not stable. */
internal object RtBuddyHeadTracking {
    init { System.loadLibrary("librepods_core") }
    private const val MOTION_PRESENT = 1 shl 8
    private val decoded = ThreadLocal.withInitial { IntArray(6) }
    private external fun decodeEnvelope(frame: ByteArray, payloadSize: Int, output: IntArray): Int
    private external fun encodeSettingPacket(service: Int, enabled: Boolean): ByteArray
    external fun legacySettingPacket(enabled: Boolean, alternate: Boolean, framed: Boolean): ByteArray

    fun complete(packet: ByteArray, size: Int = packet.size): Boolean = size in 12..packet.size &&
        AACPManager.hasExpectedHeader(packet) && packet[4] == 0x17.toByte() && packet[5] == 0.toByte() &&
        ((packet[10].toInt() and 255) or ((packet[11].toInt() and 255) shl 8)) == size - 12

    /** Delivers the discovery ID (zero if absent) and a snapshot of any motion in the frame. */
    inline fun decodeComplete(
        packet: ByteArray, size: Int, onDecoded: (Int, HeadTrackingMotion?) -> Unit
    ): Boolean {
        val values = checkNotNull(decoded.get())
        val result = decodeEnvelope(packet, size - 12, values)
        if (result < 0) return false
        val motion = if (result and MOTION_PRESENT != 0)
            HeadTrackingMotion(values[0], values[1], values[2], values[3], values[4], values[5]) else null
        onDecoded(result and 0xff, motion)
        return motion != null
    }

    fun discoveryPacket(): ByteArray = byteArrayOf(4, 0, 4, 0, 0x17, 0, 0, 0, 0x10, 0, 4, 0, 8, 1, 0x22, 0)

    fun settingPacket(service: Int, enabled: Boolean): ByteArray {
        require(service in 1..255)
        return encodeSettingPacket(service, enabled)
    }
}
