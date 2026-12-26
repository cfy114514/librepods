package me.kavishdevar.librepods.data

const val BATTERY_SESSION_MAX_OBSERVATIONS = 240
const val BATTERY_SESSION_WINDOW_MS = 4L * 60 * 60 * 1000
const val BATTERY_SESSION_SAMPLE_INTERVAL_MS = 60_000L
const val BATTERY_SESSION_MAX_GAP_MS = 5L * 60 * 1000
const val BATTERY_SESSION_MAX_DELIVERY_AGE_MS = 15_000L
const val BATTERY_SESSION_MIN_SPAN_MS = 15L * 60 * 1000

/** A discharge point from an incoming report, never a timer or cached percentage. */
data class BatterySessionObservation(val receivedAtElapsedMs: Long, val level: Int)

enum class BatterySessionPartState { WAITING, DISCHARGING, CHARGING, UNAVAILABLE, CLOCK_CHANGED }

/** Observations contain only this component's current uninterrupted discharge. */
data class BatterySessionSeries(
    val component: Int,
    val observations: List<BatterySessionObservation> = emptyList(),
    val state: BatterySessionPartState = BatterySessionPartState.WAITING,
    val lastReceivedAtElapsedMs: Long? = null,
    val level: Int? = null
)

/** Memory-only measurements from one control connection; unrelated to saved BatteryHistory. */
data class BatterySessionSnapshot(
    val address: String = "",
    val connected: Boolean = false,
    val left: BatterySessionSeries = BatterySessionSeries(BatteryComponent.LEFT),
    val right: BatterySessionSeries = BatterySessionSeries(BatteryComponent.RIGHT),
    val headset: BatterySessionSeries? = null
)
