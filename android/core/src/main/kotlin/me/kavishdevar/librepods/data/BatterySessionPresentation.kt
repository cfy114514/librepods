package me.kavishdevar.librepods.data

enum class BatterySessionEstimateState {
    DISCONNECTED, WAITING, CHARGING, UNAVAILABLE, STALE, CLOCK_CHANGED,
    COLLECTING, INSUFFICIENT_DRAIN, ROUGH_ESTIMATE
}

data class BatterySessionSidePresentation(
    val component: Int,
    val state: BatterySessionEstimateState,
    val level: Int? = null,
    val points: List<BatterySessionObservation> = emptyList(),
    val observedMinutes: Int = 0,
    val roughRemainingMinutes: Int? = null,
    val refreshAfterMs: Long? = null
)

data class BatterySessionPresentation(
    val left: BatterySessionSidePresentation = BatterySessionSidePresentation(BatteryComponent.LEFT, BatterySessionEstimateState.WAITING),
    val right: BatterySessionSidePresentation = BatterySessionSidePresentation(BatteryComponent.RIGHT, BatterySessionEstimateState.WAITING),
    val headset: BatterySessionSidePresentation? = null
) {
    /** Time to a visible change without another packet, relative to this presentation. */
    val refreshAfterMs: Long?
        get() {
            if (headset != null) return headset.refreshAfterMs
            val first = left.refreshAfterMs ?: return right.refreshAfterMs
            return minOf(first, right.refreshAfterMs ?: first)
        }
}

/** Expiry is evaluated at display time as well as ingestion; a silent connection cannot freeze an estimate. */
fun batterySessionPresentation(
    address: String, snapshot: BatterySessionSnapshot, elapsedNowMs: Long
): BatterySessionPresentation {
    val connected = snapshot.connected && batteryHistoryIdentity(address) == snapshot.address
    val first = snapshot.headset ?: snapshot.left
    val right = snapshot.right
    if (!connected) return BatterySessionPresentation(
        BatterySessionSidePresentation(snapshot.left.component, BatterySessionEstimateState.DISCONNECTED),
        BatterySessionSidePresentation(right.component, BatterySessionEstimateState.DISCONNECTED),
        snapshot.headset?.let { BatterySessionSidePresentation(it.component, BatterySessionEstimateState.DISCONNECTED) }
    )
    val firstReceipt = first.lastReceivedAtElapsedMs
    val rightReceipt = right.lastReceivedAtElapsedMs
    val admission = NativeBatterySession.admitSides(
        elapsedNowMs, BATTERY_SESSION_MAX_GAP_MS,
        first.state.ordinal, firstReceipt ?: 0, firstReceipt != null, first.level != null,
        right.state.ordinal, rightReceipt ?: 0, rightReceipt != null, right.level != null
    )
    val primary = presentBatterySessionSide(first, elapsedNowMs, admission and NativeBatterySession.SIDE_MASK)
    if (snapshot.headset != null) return BatterySessionPresentation(headset = primary)
    return BatterySessionPresentation(
        primary,
        presentBatterySessionSide(right, elapsedNowMs, admission ushr NativeBatterySession.SIDE_BITS)
    )
}

private fun presentBatterySessionSide(
    series: BatterySessionSeries, now: Long, admission: Int
): BatterySessionSidePresentation {
    val expiry = series.lastReceivedAtElapsedMs?.takeIf { it in 0..now }
        ?.let { BATTERY_SESSION_MAX_GAP_MS - (now - it) + 1 }
        ?.takeIf { it > 0 }
    if (admission != NativeBatterySession.PROJECT) {
        val state = BatterySessionEstimateState.entries[admission]
        return BatterySessionSidePresentation(series.component, state,
            series.level.takeIf { state == BatterySessionEstimateState.CHARGING },
            refreshAfterMs = expiry)
    }
    val lastReceived = requireNotNull(series.lastReceivedAtElapsedMs)
    val level = requireNotNull(series.level)

    val retained = series.observations
    val observations = LongArray(retained.size * 2)
    retained.forEachIndexed { index, point ->
        observations[2 * index] = point.receivedAtElapsedMs
        observations[2 * index + 1] = point.level.toLong()
    }
    val projection = NativeBatterySession.timedDischarge(
        observations, lastReceived, now - lastReceived, level,
        BATTERY_SESSION_MIN_SPAN_MS, BATTERY_SESSION_MAX_OBSERVATIONS
    )
    val points = if (projection and (1L shl 32) != 0L)
        (retained + BatterySessionObservation(lastReceived, level))
            .takeLast(BATTERY_SESSION_MAX_OBSERVATIONS)
    else retained
    val outcome = (projection shr 53).toInt()
    val boundary = (projection ushr 33) and 0xfffffL
    val state = when (outcome) {
        NativeBatterySession.COLLECTING -> BatterySessionEstimateState.COLLECTING
        NativeBatterySession.INSUFFICIENT_DRAIN -> BatterySessionEstimateState.INSUFFICIENT_DRAIN
        else -> BatterySessionEstimateState.ROUGH_ESTIMATE
    }
    return BatterySessionSidePresentation(
        series.component, state, level, points, projection.toInt(), outcome.takeIf { it >= 0 },
        refreshAfterMs = if (boundary == 0L) expiry else minOf(boundary, requireNotNull(expiry))
    )
}

internal object NativeBatterySession {
    init { System.loadLibrary("librepods_core") }

    const val PROJECT = 0
    const val SIDE_BITS = 4
    const val SIDE_MASK = (1 shl SIDE_BITS) - 1
    const val COLLECTING = -1
    const val INSUFFICIENT_DRAIN = -2

    /** Packed left then right admission. Nonzero results are BatterySessionEstimateState ordinals. */
    external fun admitSides(
        now: Long, maxGap: Long,
        leftState: Int, leftReceipt: Long, leftHasReceipt: Boolean, leftHasLevel: Boolean,
        rightState: Int, rightReceipt: Long, rightHasReceipt: Boolean, rightHasLevel: Boolean
    ): Int

    /** Observed minutes in bits 0–31, endpoint flag in 32, next change in ms in 33–52
     * (zero means none), signed result in 53–63. See battery_session.rs. */
    external fun timedDischarge(
        observations: LongArray, lastReceived: Long, age: Long, level: Int, minSpan: Long, limit: Int
    ): Long
}
