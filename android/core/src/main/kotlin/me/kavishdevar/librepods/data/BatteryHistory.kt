package me.kavishdevar.librepods.data

import me.kavishdevar.librepods.core.devices.Battery as DeviceBattery
import me.kavishdevar.librepods.core.devices.BatterySource
import me.kavishdevar.librepods.core.devices.isUsable

private val earbudSlots = listOf(BatteryComponent.LEFT, BatteryComponent.RIGHT, BatteryComponent.CASE)
private val headsetSlot = listOf(BatteryComponent.HEADSET)
internal val batteryComponents = earbudSlots + headsetSlot
internal const val DEFAULT_BATTERY_HISTORY_AGE_MS = 7L * 24 * 60 * 60 * 1000
private const val UNCHANGED_HISTORY_INTERVAL_MS = 30_000L

internal data class BatteryHistoryReading(val level: Int, val observedAt: Long)
internal data class BatteryHistorySnapshot(
    val address: String = "",
    val readings: Map<Int, BatteryHistoryReading> = emptyMap()
) {
    fun merge(address: String, batteries: List<Battery>, now: Long): BatteryHistorySnapshot {
        val identity = batteryHistoryIdentity(address) ?: return this
        if (now <= 0) return this
        return BatteryHistorySnapshot(identity, buildMap(batteryComponents.size) {
            if (identity == this@BatteryHistorySnapshot.address) putAll(readings)
            for (battery in batteries) {
                if (battery.component in batteryComponents && battery.isAvailableReading())
                    put(battery.component, BatteryHistoryReading(battery.level, now))
            }
        })
    }

    /** BLE batches report radio time. Keep more recent cells, even within a mixed frame. */
    fun mergeNearby(address: String, batteries: Set<DeviceBattery>, now: Long): BatteryHistorySnapshot {
        var changed: MutableMap<Int, BatteryHistoryReading>? = null
        for (cell in batteries) {
            val part = cell.component.sessionComponent()
            if (part !in earbudSlots || cell.source == BatterySource.AACP || !cell.isUsable()) continue
            val observedAt = cell.timestamp
            if (observedAt <= 0 || observedAt > now) continue
            val previous = (changed ?: readings)[part]
            if (previous != null && previous.observedAt <= now) {
                val delta = observedAt - previous.observedAt
                if (delta <= 0L || (previous.level == cell.level && delta < UNCHANGED_HISTORY_INTERVAL_MS)) continue
            }
            if (changed == null) changed = readings.toMutableMap()
            changed[part] = BatteryHistoryReading(cell.level, observedAt)
        }
        // Repeated advertisements skip both the native identity check and the disk queue.
        if (changed == null) return this
        val identity = batteryHistoryIdentity(address) ?: return this
        if (this.address.isNotEmpty() && this.address != identity) return this
        return BatteryHistorySnapshot(identity, changed)
    }

    /** The file can finish loading after a delayed advertisement. */
    fun mergeInitial(disk: BatteryHistorySnapshot, now: Long): BatteryHistorySnapshot {
        if (address != disk.address) return this
        val merged = disk.readings.toMutableMap()
        for ((part, sample) in readings) {
            val saved = merged[part]
            if (saved == null || saved.observedAt > now || sample.observedAt >= saved.observedAt) {
                merged[part] = sample
            }
        }
        return copy(readings = merged)
    }
}

fun batteryHistoryIdentity(address: String?): String? =
    address?.trim()?.takeIf { it.length == 17 }?.let(NativeBatteryIdentity::canonicalAddress)

internal object NativeBatteryIdentity {
    init { System.loadLibrary("librepods_core") }

    external fun canonicalAddress(address: String): String?
}

internal fun canRecordBleBattery(address: String, irkOwner: String?, hasEncryptionKey: Boolean, encryptionOwner: String?): Boolean {
    val identity = batteryHistoryIdentity(address) ?: return false
    return batteryHistoryIdentity(irkOwner) == identity &&
        (!hasEncryptionKey || batteryHistoryIdentity(encryptionOwner) == identity)
}

internal fun Battery.isAvailableReading(): Boolean = level in 0..100 &&
    (status == BatteryStatus.NOT_CHARGING || status == BatteryStatus.CHARGING || status == BatteryStatus.OPTIMIZED_CHARGING)

data class DisplayBattery(
    val component: Int,
    val level: Int? = null,
    val charging: Boolean = false,
    val historical: Boolean = false,
    val observedAt: Long? = null
) {
    companion object {
        const val HEADSET = BatteryComponent.HEADSET
    }
}

internal fun displayBatteries(
    address: String,
    live: List<Battery>,
    liveAvailable: Boolean,
    history: BatteryHistorySnapshot,
    showHistory: Boolean,
    now: Long,
    maxAge: Long = DEFAULT_BATTERY_HISTORY_AGE_MS,
    headset: Boolean = false
): List<DisplayBattery> = selectDisplayBatteries(address, live, liveAvailable, history, showHistory, now, maxAge, headset).readings

internal data class DisplayBatterySelection(val readings: List<DisplayBattery>, val oldestHistoryIndex: Int?)

/** Historical data is display-only: it must never drive charging or audio policy. */
internal fun selectDisplayBatteries(
    address: String,
    live: List<Battery>,
    liveAvailable: Boolean,
    history: BatteryHistorySnapshot,
    showHistory: Boolean,
    now: Long,
    maxAge: Long,
    headset: Boolean = false
): DisplayBatterySelection {
    val showStored = showHistory && maxAge > 0 && batteryHistoryIdentity(address) == history.address
    val slots = if (headset) headsetSlot else earbudSlots
    val candidates = slots.mapTo(ArrayList(slots.size)) { component ->
        val current = if (liveAvailable) live.firstOrNull { it.component == component && it.isAvailableReading() } else null
        if (current != null) {
            DisplayBattery(component, current.level, current.status != BatteryStatus.NOT_CHARGING)
        } else {
            val stored = history.readings[component]?.takeIf { showStored }
            DisplayBattery(component, stored?.level, historical = stored != null, observedAt = stored?.observedAt)
        }
    }
    if (candidates.none { it.historical }) return DisplayBatterySelection(candidates, null)

    // The native selector accepts up to three independent slots. A headset uses only
    // the first slot and keeps its own component id through storage and presentation.
    val first = candidates.first()
    val second = candidates.getOrNull(1)
    val third = candidates.getOrNull(2)
    val accepted = NativeBatteryHistory.select(
        now, maxAge,
        first.level ?: -1, first.observedAt ?: 0L,
        second?.level ?: -1, second?.observedAt ?: 0L,
        third?.level ?: -1, third?.observedAt ?: 0L
    )
    for ((index, reading) in candidates.withIndex()) {
        if (reading.historical && accepted and (1 shl index) == 0) {
            candidates[index] = DisplayBattery(reading.component)
        }
    }
    val oldestIndex = ((accepted ushr NativeBatteryHistory.SLOT_COUNT) - 1).takeIf { it >= 0 }
    return DisplayBatterySelection(candidates, oldestIndex)
}

internal object NativeBatteryHistory {
    init { System.loadLibrary("librepods_core") }

    const val SLOT_COUNT = 3

    /** Bits for valid saved readings in input order. */
    external fun persistedReadingMask(
        leftLevel: Int, leftAt: Long, rightLevel: Int, rightAt: Long, caseLevel: Int, caseAt: Long
    ): Int

    /** Three eligibility bits followed by the 1-based oldest slot, or zero for no oldest slot. */
    external fun select(
        now: Long, maxAge: Long,
        leftLevel: Int, leftAt: Long, rightLevel: Int, rightAt: Long, caseLevel: Int, caseAt: Long
    ): Int
}

/** Persist at level changes and at most once per interval for unchanged reports. */
internal class BatteryHistoryPersistence(private val intervalMs: Long = UNCHANGED_HISTORY_INTERVAL_MS) {
    private var lastSaved: BatteryHistorySnapshot? = null
    private var lastSavedAt = Long.MIN_VALUE

    fun shouldSave(snapshot: BatteryHistorySnapshot, elapsedNow: Long, force: Boolean = false): Boolean {
        val previous = lastSaved
        if (snapshot == previous) return false
        return force || previous == null || previous.address != snapshot.address ||
            previous.readings.size != snapshot.readings.size ||
            batteryComponents.any { previous.readings[it]?.level != snapshot.readings[it]?.level } ||
            lastSavedAt == Long.MIN_VALUE || elapsedNow < lastSavedAt || elapsedNow - lastSavedAt >= intervalMs
    }

    fun saved(snapshot: BatteryHistorySnapshot, elapsedNow: Long) {
        lastSaved = snapshot
        lastSavedAt = elapsedNow
    }

    fun isSaved(snapshot: BatteryHistorySnapshot): Boolean = snapshot == lastSaved
}

data class WidgetDevice(val address: String, val connected: Boolean, val readings: List<DisplayBattery>)

/** A pinned widget never borrows another pair's readings, even when the pin is offline. */
fun List<WidgetDevice>.widgetTarget(pin: String?): WidgetDevice? {
    if (pin != null) return firstOrNull { it.address == pin }
    return maxWithOrNull(compareBy<WidgetDevice> { device ->
        if (device.readings.none { it.level != null && !it.historical }) 0
        else if (device.connected) 2 else 1
    }.thenBy { device -> device.readings.maxOfOrNull { it.observedAt ?: 0L } ?: 0L }
        .thenBy { it.address })
}
