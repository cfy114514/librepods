package me.kavishdevar.librepods.data

internal enum class BatterySessionEstimateState {
    DISCONNECTED, WAITING, CHARGING, UNAVAILABLE, STALE, CLOCK_CHANGED,
    COLLECTING, INSUFFICIENT_DRAIN, ROUGH_ESTIMATE
}

internal data class BatterySessionSidePresentation(
    val component: Int,
    val state: BatterySessionEstimateState,
    val level: Int? = null,
    val points: List<BatterySessionObservation> = emptyList(),
    val observedMinutes: Int = 0,
    val roughRemainingMinutes: Int? = null
)

internal data class BatterySessionPresentation(
    val left: BatterySessionSidePresentation,
    val right: BatterySessionSidePresentation
)

/** Expiry is evaluated at display time as well as ingestion; a silent connection cannot freeze an estimate. */
internal fun batterySessionPresentation(
    address: String, snapshot: BatterySessionSnapshot, elapsedNowMs: Long
): BatterySessionPresentation {
    val connected = snapshot.connected && batteryHistoryIdentity(address) == snapshot.address
    return BatterySessionPresentation(
        presentBatterySessionSide(snapshot.left, connected, elapsedNowMs),
        presentBatterySessionSide(snapshot.right, connected, elapsedNowMs)
    )
}

private fun presentBatterySessionSide(
    series: BatterySessionSeries, connected: Boolean, now: Long
): BatterySessionSidePresentation {
    fun empty(state: BatterySessionEstimateState) = BatterySessionSidePresentation(series.component, state)
    if (!connected) return empty(BatterySessionEstimateState.DISCONNECTED)
    val lastReceived = series.lastReceivedAtElapsedMs
    if (now < 0 || (lastReceived != null && (lastReceived < 0 || lastReceived > now)))
        return empty(BatterySessionEstimateState.CLOCK_CHANGED)
    if (lastReceived == null) return empty(if (series.state == BatterySessionPartState.CLOCK_CHANGED)
        BatterySessionEstimateState.CLOCK_CHANGED else BatterySessionEstimateState.WAITING)
    if (now - lastReceived > BATTERY_SESSION_MAX_GAP_MS) return empty(BatterySessionEstimateState.STALE)
    if (series.state == BatterySessionPartState.UNAVAILABLE) return empty(BatterySessionEstimateState.UNAVAILABLE)
    val level = series.level ?: return empty(BatterySessionEstimateState.WAITING)
    if (series.state == BatterySessionPartState.CHARGING)
        return BatterySessionSidePresentation(series.component, BatterySessionEstimateState.CHARGING, level)

    val retained = series.observations
    // Retention may omit a recent unchanged report. It is still a real received observation, so
    // use that exact timestamp as the end point without generating periodic synthetic samples.
    val points = if (retained.lastOrNull()?.receivedAtElapsedMs?.let { it < lastReceived } == true)
        (retained + BatterySessionObservation(lastReceived, level))
            .takeLast(BATTERY_SESSION_MAX_OBSERVATIONS)
    else retained
    val duration = points.firstOrNull()?.let { lastReceived - it.receivedAtElapsedMs } ?: 0L
    val base = BatterySessionSidePresentation(series.component, BatterySessionEstimateState.COLLECTING,
        level, points, (duration / 60_000).coerceAtMost(Int.MAX_VALUE.toLong()).toInt())
    if (points.size < 4 || duration < BATTERY_SESSION_MIN_SPAN_MS) return base

    val observations = LongArray(points.size * 2)
    points.forEachIndexed { index, point ->
        observations[2 * index] = point.receivedAtElapsedMs
        observations[2 * index + 1] = point.level.toLong()
    }
    val minutes = NativeBatterySession.remainingMinutes(
        observations, lastReceived, now - lastReceived, level, BATTERY_SESSION_MIN_SPAN_MS
    )
    return if (minutes < 0) base.copy(state = BatterySessionEstimateState.INSUFFICIENT_DRAIN)
    else base.copy(state = BatterySessionEstimateState.ROUGH_ESTIMATE, roughRemainingMinutes = minutes)
}

private object NativeBatterySession {
    init { System.loadLibrary("librepods_core") }

    /** Observations are chronological timestamp/level pairs. A negative result means insufficient drain. */
    external fun remainingMinutes(
        observations: LongArray, lastReceived: Long, age: Long, level: Int, minSpan: Long
    ): Int
}
