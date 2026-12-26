package me.kavishdevar.librepods.data

/** Reference codec from the legacy application, linked only in these JVM tests. */
internal object NativeEqualizer {
    init { System.loadLibrary("librepods_core") }

    external fun encode(state: Int, low: Int, mid: Int, high: Int, framed: Boolean): ByteArray
    external fun decode(packet: ByteArray): Long
}
