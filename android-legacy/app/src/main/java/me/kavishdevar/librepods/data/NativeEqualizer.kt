package me.kavishdevar.librepods.data

internal interface EqualizerScale {
    fun offset(level: Int, limit: Float): Float
    fun level(offset: Float, limit: Float): Int
    fun drag(offset: Float, delta: Float, limit: Float): Float
}

internal object NativeEqualizer : EqualizerScale {
    init { System.loadLibrary("librepods_core") }

    external override fun offset(level: Int, limit: Float): Float
    external override fun level(offset: Float, limit: Float): Int
    external override fun drag(offset: Float, delta: Float, limit: Float): Float
    external fun encode(state: Int, low: Int, mid: Int, high: Int, framed: Boolean): ByteArray

    /** Unsigned length in the low 16 bits, then signed state, low, mid and high bytes. */
    external fun decode(packet: ByteArray): Long
    external fun encodeHeadphone(bands: FloatArray, phone: Byte, media: Byte): ByteArray

    /** Fills the eight bands and returns the phone and media flags in bits 0 and 1. */
    external fun decodeHeadphone(packet: ByteArray, bands: FloatArray): Int
}
