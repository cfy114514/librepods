package me.kavishdevar.librepods.data

@JvmInline
internal value class SystemHeadsetBatteryReport(private val packed: Int) {
    val percent: Int? get() = if (packed < 0) null else packed and 0xff

    /** Android decodes Apple values 0..9 as 10..100%. An exact 0% has no vendor value. */
    val vendorIndicator: Int? get() = if (packed <= 0) null else packed ushr 8
}

/** Only live buds contribute to the system's unified headset battery; the case is independent. */
internal fun systemHeadsetBatteryReport(batteries: List<Battery>): SystemHeadsetBatteryReport {
    if (batteries.isEmpty()) return SystemHeadsetBatteryReport(-1)
    val readings = IntArray(3 * batteries.size)
    var offset = 0
    for (battery in batteries) {
        readings[offset++] = battery.component
        readings[offset++] = battery.level
        readings[offset++] = battery.status
    }
    return SystemHeadsetBatteryReport(NativeSystemBatteryLevel.report(readings))
}

private object NativeSystemBatteryLevel {
    init { System.loadLibrary("librepods_core") }

    /** Returns -1 with no reading, or the exact percent followed by Apple's vendor indicator. */
    external fun report(readings: IntArray): Int
}
