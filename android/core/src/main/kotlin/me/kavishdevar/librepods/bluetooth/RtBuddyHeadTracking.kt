package me.kavishdevar.librepods.bluetooth

/** Reuse the fork's validated SensorDataWX descriptor parser without parsing motion twice. */
internal object RtBuddyHeadTracking {
    init { System.loadLibrary("librepods_core") }
    private external fun decodeEnvelope(frame: ByteArray, payloadSize: Int, output: IntArray): Int

    fun discover(frame: ByteArray): Int? {
        if (frame.size < 12) return null
        val length = (frame[10].toInt() and 255) or ((frame[11].toInt() and 255) shl 8)
        if (length != frame.size - 12) return null
        val decoded = decodeEnvelope(frame, length, IntArray(6))
        return if (decoded <= 0) null else (decoded and 255).takeIf { it != 0 }
    }
}
