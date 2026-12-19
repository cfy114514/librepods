package me.kavishdevar.librepods.bluetooth

class AACPManager {
    var session = 1L
    fun captureDeviceSession() = session

    companion object {
        enum class StemPressType { SINGLE_PRESS, DOUBLE_PRESS, TRIPLE_PRESS, LONG_PRESS }
        enum class StemPressBudType { LEFT, RIGHT }
    }
}
