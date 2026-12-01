package me.kavishdevar.librepods.presentation.components

import me.kavishdevar.librepods.data.Battery

internal data class BatteryIndicators(val left: Battery?, val right: Battery?, val case: Battery?, val combined: Battery?)

internal object NativeBatteryView {
    init { System.loadLibrary("librepods_core") }

    private external fun selectIndices(buffer: IntArray)

    fun select(readings: List<Battery>): BatteryIndicators {
        // Rust writes the four indices into the header. Each input record occupies three integers.
        val headerSize = 4
        val buffer = IntArray(headerSize + readings.size * 3)
        var offset = headerSize
        for (reading in readings) {
            buffer[offset++] = reading.component
            buffer[offset++] = reading.level
            buffer[offset++] = reading.status
        }
        selectIndices(buffer)
        fun reading(slot: Int) = readings.getOrNull(buffer[slot])
        return BatteryIndicators(reading(0), reading(1), reading(2), reading(3))
    }
}
