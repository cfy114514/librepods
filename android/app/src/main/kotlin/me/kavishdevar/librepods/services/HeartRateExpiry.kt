package me.kavishdevar.librepods.services

import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import me.kavishdevar.librepods.core.data.heartrate.HeartRateSample

private const val LIVE_WINDOW_MS = 15_000L

internal fun HeartRateSample.remainingLiveMillis(now: Long): Long {
    val received = receivedElapsedMillis ?: return 0
    val age = now - received
    return if (age in 0L until LIVE_WINDOW_MS) LIVE_WINDOW_MS - age else 0
}

/** Coroutine delays can pause in deep sleep. Recheck the original receipt time
 * when the display wakes, without waking the phone or replaying a history write. */
internal suspend fun Flow<HeartRateSample?>.expireReadings(
    lastWake: StateFlow<Long>,
    elapsedMillis: () -> Long,
    expire: (HeartRateSample) -> Unit
) {
    combine(lastWake) { sample, _ -> sample }.collectLatest { sample ->
        if (sample != null) {
            delay(sample.remainingLiveMillis(elapsedMillis()))
            expire(sample)
        }
    }
}
