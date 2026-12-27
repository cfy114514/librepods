package me.kavishdevar.librepods.core.data.heartrate

import kotlin.time.Instant

data class HeartRateSample(
    val bpm: Int,
    val timestamp: Instant,
    /** Elapsed realtime on receipt. Only present in memory for a live report. */
    val receivedElapsedMillis: Long? = null
)
