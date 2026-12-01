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
    external fun encode(opcode: Byte, state: Int, low: Int, mid: Int, high: Int): ByteArray
    external fun decode(packet: ByteArray): IntArray
}
