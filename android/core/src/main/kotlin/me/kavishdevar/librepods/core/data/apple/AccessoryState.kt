package me.kavishdevar.librepods.core.data.apple

enum class AccessoryState {
    Disconnected,
    Idle,
    Music,
    Call,
    Ringing,
    HangingUp,
    Unknown;

    companion object {
        fun fromProximity(byte: Byte): AccessoryState {
            return when (byte.toInt()) {
                0x00 -> Disconnected
                0x04 -> Idle
                0x05 -> Music
                // Both one-source and two-source calls must block media shortcuts.
                // Match the whole byte so reserved flags can't enable a takeover.
                0x06, 0x0a -> Call
                0x07, 0x0b -> Ringing
                // 0x09 can also occur with two sources. Without corroboration,
                // keep call protection and never treat this as ordinary music.
                0x09 -> HangingUp
                else -> Unknown
            }
        }
    }
}
