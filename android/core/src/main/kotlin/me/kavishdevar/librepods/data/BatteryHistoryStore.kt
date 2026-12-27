package me.kavishdevar.librepods.data

import android.content.Context
import android.os.SystemClock
import android.util.Log
import androidx.core.content.edit
import java.io.Closeable
import kotlinx.coroutines.Dispatchers
import me.kavishdevar.librepods.core.devices.Battery as DeviceBattery

internal class BatteryHistoryStore(context: Context, address: String) : Closeable {
    private val repository = BatteryHistoryRepositories.open(context.applicationContext, address)
    private val lease = repository.claim()
    val snapshots get() = repository.snapshots

    fun snapshot(): BatteryHistorySnapshot = repository.snapshot()
    fun loadedSnapshot(): BatteryHistorySnapshot = repository.loadedSnapshot()
    fun record(address: String, batteries: List<Battery>) { lease.record(address, batteries) }
    fun recordNearby(address: String, batteries: Set<DeviceBattery>) {
        lease.recordNearby(address, batteries)
    }
    fun flush() { lease.flush() }
    override fun close() { lease.close() }
}

private object BatteryHistoryRepositories {
    private val stores = mutableMapOf<String, BatteryHistoryRepository>()

    @Synchronized fun open(context: Context, address: String): BatteryHistoryRepository =
        stores.getOrPut(address) { create(context, address) }

    private fun create(context: Context, peer: String): BatteryHistoryRepository {
        val preferences by lazy { context.getSharedPreferences("battery_history_${peer.replace(":", "")}", Context.MODE_PRIVATE) }
        return BatteryHistoryRepository(BatteryHistorySnapshot(), Dispatchers.IO,
            save = { snapshot -> preferences.edit {
                clear()
                putInt("version", 1)
                putString("address", snapshot.address)
                snapshot.readings.forEach { (component, reading) ->
                    putInt("level_$component", reading.level)
                    putLong("seen_$component", reading.observedAt)
                }
            } }, elapsed = SystemClock::elapsedRealtime, wallTime = System::currentTimeMillis,
            onError = { Log.w("BatteryHistory", "Could not load or save battery history", it) },
            load = {
                val values = if (preferences.contains("version")) preferences.all
                    else context.getSharedPreferences("battery_history", Context.MODE_PRIVATE).all
                decodeBatteryHistory(values).takeIf { it.address == batteryHistoryIdentity(peer) } ?: BatteryHistorySnapshot()
            })
    }
}

/** Version 1 keys are per component id. Old files have no headset entry and need no migration. */
internal fun decodeBatteryHistory(values: Map<String, *>): BatteryHistorySnapshot {
    if (values["version"] != 1) return BatteryHistorySnapshot()
    val address = batteryHistoryIdentity(values["address"] as? String) ?: return BatteryHistorySnapshot()
    val valid = buildMap<Int, BatteryHistoryReading>(batteryComponents.size) {
        val levels = IntArray(NativeBatteryHistory.SLOT_COUNT)
        val times = LongArray(NativeBatteryHistory.SLOT_COUNT)
        for (start in batteryComponents.indices step NativeBatteryHistory.SLOT_COUNT) {
            val slots = minOf(batteryComponents.size - start, NativeBatteryHistory.SLOT_COUNT)
            if (slots == 1 && "level_${batteryComponents[start]}" !in values) continue
            levels.fill(-1)
            times.fill(0L)
            for (offset in 0 until slots) {
                val component = batteryComponents[start + offset]
                levels[offset] = values["level_$component"] as? Int ?: -1
                times[offset] = values["seen_$component"] as? Long ?: 0L
            }
            val accepted = NativeBatteryHistory.persistedReadingMask(
                levels[0], times[0], levels[1], times[1], levels[2], times[2]
            )
            for (offset in 0 until slots) {
                if (accepted and (1 shl offset) != 0) {
                    put(batteryComponents[start + offset], BatteryHistoryReading(levels[offset], times[offset]))
                }
            }
        }
    }
    return BatteryHistorySnapshot(address, valid)
}
