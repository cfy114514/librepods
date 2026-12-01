package me.kavishdevar.librepods.bluetooth

internal object NativeAacp {
    init { System.loadLibrary("librepods_core") }

    const val SET_OWNERSHIP_TO_FALSE = 1
    const val REVERSE_BANNER_TAPPED = 2
    const val SHOW_NEARBY_UI = 4
    private val routingDeviceTypes = arrayOf("iPad", "Mac", "iPhone", "Linux", "Android")

    external fun routingFlags(packet: ByteArray): Int

    /** Each reading packs unsigned component, level and status bytes, in that order. */
    external fun batteryReadings(packet: ByteArray): IntArray?

    fun routingDeviceType(flags: Int): String? = routingDeviceTypes.getOrNull((flags ushr 3) - 1)
}
