package me.kavishdevar.librepods.bluetooth

internal object NativeBleStatus {
    init { System.loadLibrary("librepods_core") }

    private external fun readPacked(data: ByteArray, decrypted: ByteArray?): Long

    fun decode(data: ByteArray, decrypted: ByteArray?) = BleStatusFields(readPacked(data, decrypted))
}

/** Three battery bytes, flags, model ID, color and connection code in one JNI value. */
@JvmInline
internal value class BleStatusFields(private val bits: Long) {
    val left get() = BleBatteryReading(bits.toInt())
    val right get() = BleBatteryReading((bits ushr 8).toInt())
    val case get() = BleBatteryReading((bits ushr 16).toInt())
    val paired get() = bits and (1L shl 24) != 0L
    val leftInEar get() = bits and (1L shl 25) != 0L
    val rightInEar get() = bits and (1L shl 26) != 0L
    val lidOpen get() = bits and (1L shl 27) != 0L
    val lidOpenCounter get() = (bits ushr 28).toInt() and 7
    val modelId get() = (bits ushr 32).toInt() and 0xffff
    val colorCode get() = (bits ushr 48).toByte()
    val connectionCode get() = (bits ushr 56).toByte()
}

@JvmInline
internal value class BleBatteryReading(private val bits: Int) {
    val level: Int? get() = (bits and 0x7F).takeIf { it <= 100 }
    val charging get() = bits and 0x80 != 0
}
