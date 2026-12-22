package me.kavishdevar.librepods.bluetooth

/** The same rename codec used by the 1.x compatibility build. */
internal object NativeAacp {
    init { System.loadLibrary("librepods_core") }

    external fun validateRename(name: String): Int
    external fun encodeRename(name: String): ByteArray
}
