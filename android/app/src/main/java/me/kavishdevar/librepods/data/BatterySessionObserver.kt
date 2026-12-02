package me.kavishdevar.librepods.data

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import me.kavishdevar.librepods.utils.ObservationSampler

internal const val BATTERY_SESSION_DISPLAY_INTERVAL_MS = 15_000L
internal const val BATTERY_SESSION_AVAILABILITY_MAX_AGE_MS = 30_000L

internal class BatterySessionObserver(private val address: String) : ObservationSampler<Boolean>() {
    fun presentations(snapshots: Flow<BatterySessionSnapshot>, clock: Flow<Long>, elapsedRealtime: () -> Long):
        Flow<BatterySessionPresentation> = combine(snapshots, clock, samples) { snapshot, _, _ ->
            val now = elapsedRealtime()
            val evidence = samples.value
            val available = evidence?.value == true && evidence.startedAt in 0..now &&
                now - evidence.startedAt <= BATTERY_SESSION_AVAILABILITY_MAX_AGE_MS
            batterySessionPresentation(address, if (available) snapshot else snapshot.copy(connected = false), now)
        }.distinctUntilChanged()
}
