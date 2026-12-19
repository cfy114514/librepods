package me.kavishdevar.librepods.presentation

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import me.kavishdevar.librepods.data.ConnectionHealthReport
import me.kavishdevar.librepods.data.ConnectionHealthSnapshot
import me.kavishdevar.librepods.data.HealthPlatformEvidence
import me.kavishdevar.librepods.data.connectionHealthReport
import me.kavishdevar.librepods.utils.ObservationSampler

/** One observer belongs to one UI selection and service binding; late reads cannot publish. */
internal class ConnectionHealthObserver(private val peer: String?) :
    ObservationSampler<Pair<ConnectionHealthSnapshot?, HealthPlatformEvidence?>>() {
    @Synchronized fun currentReport(now: Long): ConnectionHealthReport? {
        if (closed) return null
        val evidence = samples.value?.value
        return connectionHealthReport(peer, evidence?.first, evidence?.second, now)
    }

    fun reports(clock: Flow<Long>, elapsedRealtime: () -> Long): Flow<ConnectionHealthReport> =
        combine(clock, samples) { _, _ -> currentReport(elapsedRealtime()) }.filterNotNull().distinctUntilChanged()
}
