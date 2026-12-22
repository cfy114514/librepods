package me.kavishdevar.librepods.data

import android.content.Context
import android.os.SystemClock
import android.util.Log
import androidx.core.content.edit
import java.io.Closeable
import kotlinx.coroutines.Dispatchers

internal class BatteryHistoryStore @JvmOverloads constructor(context: Context, writable: Boolean = false) : Closeable {
    private val repository = BatteryHistoryRepositories.open(context.applicationContext)
    private val lease = if (writable) repository.claim() else null
    val snapshots get() = repository.snapshots

    fun snapshot(): BatteryHistorySnapshot = repository.snapshot()
    fun loadedSnapshot(): BatteryHistorySnapshot = repository.loadedSnapshot()
    fun record(address: String, batteries: List<Battery>) { lease?.record(address, batteries) }
    fun flush() { lease?.flush() }
    override fun close() { lease?.close() }
}

private object BatteryHistoryRepositories {
    @Volatile private var repository: BatteryHistoryRepository? = null
    fun open(context: Context): BatteryHistoryRepository {
        val existing = repository ?: synchronized(this) {
            repository ?: return create(context).also { repository = it }
        }
        existing.requestInitialLoad()
        return existing
    }

    private fun create(context: Context): BatteryHistoryRepository {
        // Both opening preferences and awaiting XML loading happen only in IO.
        val preferences by lazy { context.getSharedPreferences("battery_history", Context.MODE_PRIVATE) }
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
            load = { decode(preferences.all) })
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
