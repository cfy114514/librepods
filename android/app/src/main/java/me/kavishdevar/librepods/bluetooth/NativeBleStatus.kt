package me.kavishdevar.librepods.bluetooth

internal object NativeBleStatus {
    init { System.loadLibrary("librepods_core") }

    private external fun read(data: ByteArray, decrypted: ByteArray?): Int

    fun decode(data: ByteArray, decrypted: ByteArray?) = BleStatusFields(read(data, decrypted))
}

/** The native decoder returns three battery bytes (level in bits 0–6, charging in bit 7)
 * and a flags byte. A single primitive crosses JNI for each admitted advertisement. */
@JvmInline
internal value class BleStatusFields(private val bits: Int) {
    val left get() = BleBatteryReading(bits)
    val right get() = BleBatteryReading(bits ushr 8)
    val case get() = BleBatteryReading(bits ushr 16)
    val paired get() = bits and (1 shl 24) != 0
    val leftInEar get() = bits and (1 shl 25) != 0
    val rightInEar get() = bits and (1 shl 26) != 0
    val lidOpen get() = bits and (1 shl 27) != 0
}

@JvmInline
internal value class BleBatteryReading(private val bits: Int) {
    val level: Int? get() = (bits and 0x7F).takeIf { it <= 100 }
    val charging get() = bits and 0x80 != 0
}
