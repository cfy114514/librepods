package me.kavishdevar.librepods.core.bluetooth.ble

import android.os.SystemClock
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.mapNotNull

/** Relative Bluetooth signal strength. Never interpret this as a distance or bearing. */
data class NearbySignal(val dbm: Int, val trend: Trend) {
    enum class Trend { SAMPLING, STRONGER, STEADY, WEAKER }
}

data class NearbyReadings(
    val earbuds: NearbySignal? = null,
    val case: NearbySignal? = null,
    /** Only after a signal expires. Local observation times for this search, never stored. */
    val lastEarbudsAtMillis: Long? = null,
    val lastCaseAtMillis: Long? = null
)

internal const val SIGNAL_LIFETIME_NS = 5_000_000_000L

internal data class NearbySample(val dbm: Int, val time: Long, val observedAt: Long)
private data class MeterReading(val live: NearbySignal? = null, val lastSeen: Long? = null)

/** Two short medians avoid turning an individual reflection or a burst into a direction change. */
internal class SignalHistory {
    private val samples = ArrayDeque<NearbySample>(6)

    fun accept(sample: NearbySample): NearbySignal? {
        val (dbm, time) = sample
        if (dbm !in -126..-1 || time < 0L) return null
        samples.lastOrNull()?.let { previous ->
            val elapsed = time - previous.time
            if (elapsed < 250_000_000L) return null
            if (elapsed >= SIGNAL_LIFETIME_NS) samples.clear()
        }

        while (samples.isNotEmpty() && (samples.size == 6 || time - samples.first().time > 8_000_000_000L)) {
            samples.removeFirst()
        }
        samples.addLast(sample)
        val current = if (samples.size >= 3) median(samples.size - 3) else dbm
        val trend = when {
            samples.size < 6 -> NearbySignal.Trend.SAMPLING
            current - median(0) >= 5 -> NearbySignal.Trend.STRONGER
            current - median(0) <= -5 -> NearbySignal.Trend.WEAKER
            else -> NearbySignal.Trend.STEADY
        }
        return NearbySignal(current, trend)
    }

    private fun median(index: Int): Int {
        val a = samples[index].dbm
        val b = samples[index + 1].dbm
        val c = samples[index + 2].dbm
        return a + b + c - minOf(a, b, c) - maxOf(a, b, c)
    }
}

/**
 * A single paired accessory. These samples are never stored in the device state or on disk.
 * Listening does not start a scanner or change the user's scan and batching settings.
 */
internal class NearbySignals(private val now: () -> Long = SystemClock::elapsedRealtimeNanos) {
    private val buds = Meter()
    private val chargingCase = Meter()

    val readings: Flow<NearbyReadings> = combine(buds.readings, chargingCase.readings) { buds, case ->
        NearbyReadings(buds.live, case.live, buds.lastSeen, case.lastSeen)
    }

    fun earbuds(dbm: Int, time: Long, observedAt: Long) = buds.offer(dbm, time, observedAt)
    fun case(dbm: Int, time: Long, observedAt: Long) = chargingCase.offer(dbm, time, observedAt)

    private inner class Meter {
        private val samples = MutableSharedFlow<NearbySample>(
            extraBufferCapacity = 16, onBufferOverflow = BufferOverflow.DROP_OLDEST
        )

        fun offer(dbm: Int, time: Long, observedAt: Long) {
            if (samples.subscriptionCount.value != 0) samples.tryEmit(NearbySample(dbm, time, observedAt))
        }

        val readings: Flow<MeterReading> = channelFlow {
            val started = now()
            val history = SignalHistory()
            send(MeterReading())
            samples.mapNotNull { sample ->
                val age = now() - sample.time
                if (sample.time < started || age !in 0L until SIGNAL_LIFETIME_NS) return@mapNotNull null
                val signal = history.accept(sample) ?: return@mapNotNull null
                signal to sample
            }.collectLatest { (signal, sample) ->
                // A batch can arrive near expiry. Never give a delayed report a new five seconds.
                val remaining = SIGNAL_LIFETIME_NS - (now() - sample.time)
                if (remaining > 0) {
                    // Do not include time in live values. Repeated strengths
                    // extend freshness without redrawing either meter.
                    send(MeterReading(live = signal))
                    delay((remaining + 999_999L) / 1_000_000L)
                }
                send(MeterReading(lastSeen = sample.observedAt.takeIf { it > 0 }))
            }
        }.distinctUntilChanged()
    }
}
