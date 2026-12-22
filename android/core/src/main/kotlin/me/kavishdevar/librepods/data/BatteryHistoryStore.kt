package me.kavishdevar.librepods.data

import android.content.Context
import android.os.SystemClock
import android.util.Log
import androidx.core.content.edit
import java.io.Closeable
import kotlinx.coroutines.Dispatchers

internal class BatteryHistoryStore(context: Context, address: String) : Closeable {
    private val repository = BatteryHistoryRepositories.open(context.applicationContext, address)
    private val lease = repository.claim()
    val snapshots get() = repository.snapshots

    fun snapshot(): BatteryHistorySnapshot = repository.snapshot()
    fun loadedSnapshot(): BatteryHistorySnapshot = repository.loadedSnapshot()
    fun record(address: String, batteries: List<Battery>) { lease.record(address, batteries) }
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
                decode(values).takeIf { it.address == batteryHistoryIdentity(peer) } ?: BatteryHistorySnapshot()
            })
    }

    private fun decode(values: Map<String, *>): BatteryHistorySnapshot {
        if (values["version"] != 1) return BatteryHistorySnapshot()
        val address = batteryHistoryIdentity(values["address"] as? String ?: "") ?: return BatteryHistorySnapshot()
        val levels = IntArray(batteryComponents.size)
        val times = LongArray(batteryComponents.size)
        for ((index, component) in batteryComponents.withIndex()) {
            levels[index] = values["level_$component"] as? Int ?: -1
            times[index] = values["seen_$component"] as? Long ?: 0L
        }
        val accepted = NativeBatteryHistory.persistedReadingMask(
            levels[0], times[0], levels[1], times[1], levels[2], times[2]
        )
        return BatteryHistorySnapshot(address, buildMap(batteryComponents.size) {
            for ((index, component) in batteryComponents.withIndex()) {
                if (accepted and (1 shl index) != 0)
                    put(component, BatteryHistoryReading(levels[index], times[index]))
            }
        })
    }
}
