package me.kavishdevar.librepods.data

internal val batteryComponents = listOf(BatteryComponent.LEFT, BatteryComponent.RIGHT, BatteryComponent.CASE)
internal const val DEFAULT_BATTERY_HISTORY_AGE_MS = 7L * 24 * 60 * 60 * 1000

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
        const val HEADSET = 1
    }
}

internal fun displayBatteries(
    address: String,
    live: List<Battery>,
    liveAvailable: Boolean,
    history: BatteryHistorySnapshot,
    showHistory: Boolean,
    now: Long,
    maxAge: Long = DEFAULT_BATTERY_HISTORY_AGE_MS
): List<DisplayBattery> = selectDisplayBatteries(address, live, liveAvailable, history, showHistory, now, maxAge).readings

internal data class DisplayBatterySelection(val readings: List<DisplayBattery>, val oldestHistoryIndex: Int?)

/** Historical data is display-only: it must never drive charging or audio policy. */
internal fun selectDisplayBatteries(
    address: String,
    live: List<Battery>,
    liveAvailable: Boolean,
    history: BatteryHistorySnapshot,
    showHistory: Boolean,
    now: Long,
    maxAge: Long
): DisplayBatterySelection {
    val showStored = showHistory && maxAge > 0 && batteryHistoryIdentity(address) == history.address
    val candidates = batteryComponents.mapTo(ArrayList(batteryComponents.size)) { component ->
        val current = if (liveAvailable) live.firstOrNull { it.component == component && it.isAvailableReading() } else null
        if (current != null) {
            DisplayBattery(component, current.level, current.status != BatteryStatus.NOT_CHARGING)
        } else {
            val stored = history.readings[component]?.takeIf { showStored }
            DisplayBattery(component, stored?.level, historical = stored != null, observedAt = stored?.observedAt)
        }
    }
    if (candidates.none { it.historical }) return DisplayBatterySelection(candidates, null)

    val (left, right, case) = candidates
    val accepted = NativeBatteryHistory.select(
        now, maxAge,
        left.level ?: -1, left.observedAt ?: 0L,
        right.level ?: -1, right.observedAt ?: 0L,
        case.level ?: -1, case.observedAt ?: 0L
    )
    for ((index, reading) in candidates.withIndex()) {
        if (reading.historical && accepted and (1 shl index) == 0) {
            candidates[index] = DisplayBattery(reading.component)
        }
    }
    val oldestIndex = ((accepted ushr batteryComponents.size) - 1).takeIf { it >= 0 }
    return DisplayBatterySelection(candidates, oldestIndex)
}

internal object NativeBatteryHistory {
    init { System.loadLibrary("librepods_core") }

    /** Bits for valid saved readings in left, right, case order. */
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
internal class BatteryHistoryPersistence(private val intervalMs: Long = 30_000) {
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
