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
    val observations = LongArray(retained.size * 2)
    retained.forEachIndexed { index, point ->
        observations[2 * index] = point.receivedAtElapsedMs
        observations[2 * index + 1] = point.level.toLong()
    }
    val projection = NativeBatterySession.projectDischarge(
        observations, lastReceived, now - lastReceived, level,
        BATTERY_SESSION_MIN_SPAN_MS, BATTERY_SESSION_MAX_OBSERVATIONS
    )
    val points = if (projection and (1L shl 32) != 0L)
        (retained + BatterySessionObservation(lastReceived, level))
            .takeLast(BATTERY_SESSION_MAX_OBSERVATIONS)
    else retained
    val outcome = (projection shr 33).toInt()
    val state = when (outcome) {
        NativeBatterySession.COLLECTING -> BatterySessionEstimateState.COLLECTING
        NativeBatterySession.INSUFFICIENT_DRAIN -> BatterySessionEstimateState.INSUFFICIENT_DRAIN
        else -> BatterySessionEstimateState.ROUGH_ESTIMATE
    }
    return BatterySessionSidePresentation(
        series.component, state, level, points, projection.toInt(), outcome.takeIf { it >= 0 }
    )
}

private object NativeBatterySession {
    init { System.loadLibrary("librepods_core") }

    const val COLLECTING = -1
    const val INSUFFICIENT_DRAIN = -2

    /** Observed minutes in the low word, endpoint flag in bit 32, signed outcome in the upper bits. */
    external fun projectDischarge(
        observations: LongArray, lastReceived: Long, age: Long, level: Int, minSpan: Long, limit: Int
    ): Long
}
