package me.kavishdevar.librepods.data

object BatteryComponent {
    const val HEADSET = 1
    const val LEFT = 4
    const val RIGHT = 2
    const val CASE = 8
}

internal data class Battery(val component: Int, val level: Int, val status: Int)

internal object BatteryStatus {
    const val CHARGING = 1
    const val NOT_CHARGING = 2
    const val DISCONNECTED = 4
    const val OPTIMIZED_CHARGING = 5
}
