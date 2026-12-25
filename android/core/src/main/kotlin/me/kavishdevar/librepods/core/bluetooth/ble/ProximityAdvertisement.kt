package me.kavishdevar.librepods.core.bluetooth.ble

import me.kavishdevar.librepods.core.bluetooth.MacAddress
import me.kavishdevar.librepods.core.devices.Battery
import me.kavishdevar.librepods.core.devices.BatteryComponent
import me.kavishdevar.librepods.core.devices.BatterySource
import me.kavishdevar.librepods.core.devices.BatteryStatus
import me.kavishdevar.librepods.core.devices.isUsable
import me.kavishdevar.librepods.core.devices.mergeReadings

/** Only the bytes inside a complete 0x07 record belong to it. Later records may follow. */
internal fun ByteArray.proximityRecord(): ByteArray? {
    var offset = 0
    while (offset + 2 <= size) {
        val length = this[offset + 1].toInt() and 0x1F
        val end = offset + 2 + length
        if (end > size) return null
        if (this[offset].toInt() == 0x07 && length > 0) {
            val supported = when (this[offset + 2].toInt()) {
                0x01 -> length == 25 // buds, status and a 16-byte block
                0x06 -> length >= 17 // case
                else -> false
            }
            if (supported) return if (offset == 0 && end == size) this else copyOfRange(offset, end)
        }
        offset = end
    }
    return null
}

internal fun ByteArray.readBleBatteries(
    source: BatterySource, observedAt: Long, case: Int, left: Int, right: Int
): Set<Battery> = buildSet {
    fun read(component: BatteryComponent, offset: Int) {
        val raw = this@readBleBatteries[offset].toInt() and 0xFF
        val level = raw and 0x7F
        if (level > 100) return
        val status = if (raw and 0x80 != 0) BatteryStatus.CHARGING else BatteryStatus.NOT_CHARGING
        add(Battery(component, level, status, source, observedAt))
    }
    read(BatteryComponent.CASE, case)
    read(BatteryComponent.LEFT, left)
    read(BatteryComponent.RIGHT, right)
}

/** Both advertisers can report any component and a delayed batch may arrive out of order. */
internal class BleBatteryOrder {
    private val lastSeen = mutableMapOf<MacAddress, MutableMap<BatteryComponent, Long>>()

    fun accept(address: MacAddress, received: Long, batteries: Set<Battery>): Set<Battery> {
        val byComponent = lastSeen.getOrPut(address) { mutableMapOf() }
        return batteries.filterTo(mutableSetOf()) { reading ->
            if (received <= (byComponent[reading.component] ?: -1L)) return@filterTo false
            byComponent[reading.component] = received
            true
        }
    }

    fun forget(address: MacAddress) { lastSeen.remove(address) }
    fun clear() { lastSeen.clear() }
}

/** A newer control-channel reading wins over an earlier but delayed Bluetooth scan. */
internal fun Set<Battery>.mergeBleReadings(updates: Set<Battery>): Set<Battery> {
    if (updates.isEmpty()) return this
    val now = System.currentTimeMillis()
    return mergeReadings(updates.filterTo(mutableSetOf()) { next ->
        none { it.component == next.component && it.source == BatterySource.AACP && it.isUsable() &&
            it.timestamp >= next.timestamp && it.timestamp <= now }
    })
}
