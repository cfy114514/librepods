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

data class NearbyReadings(val earbuds: NearbySignal? = null, val case: NearbySignal? = null)

internal const val SIGNAL_LIFETIME_NS = 5_000_000_000L

private data class Sample(val dbm: Int, val time: Long)

/** Two short medians avoid turning an individual reflection or a burst into a direction change. */
internal class SignalHistory {
    private val samples = ArrayDeque<Sample>(6)

    fun accept(dbm: Int, time: Long): NearbySignal? {
        if (dbm !in -126..-1 || time < 0L) return null
        samples.lastOrNull()?.let { previous ->
            val elapsed = time - previous.time
            if (elapsed < 250_000_000L) return null
            if (elapsed >= SIGNAL_LIFETIME_NS) samples.clear()
        }

        while (samples.isNotEmpty() && (samples.size == 6 || time - samples.first().time > 8_000_000_000L)) {
            samples.removeFirst()
        }
        samples.addLast(Sample(dbm, time))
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

    val readings: Flow<NearbyReadings> = combine(buds.readings, chargingCase.readings, ::NearbyReadings)

    fun earbuds(dbm: Int, time: Long) = buds.offer(dbm, time)
    fun case(dbm: Int, time: Long) = chargingCase.offer(dbm, time)

    private inner class Meter {
        private val samples = MutableSharedFlow<Sample>(
            extraBufferCapacity = 16, onBufferOverflow = BufferOverflow.DROP_OLDEST
        )

        fun offer(dbm: Int, time: Long) {
            if (samples.subscriptionCount.value != 0) samples.tryEmit(Sample(dbm, time))
        }

        val readings: Flow<NearbySignal?> = channelFlow {
            val started = now()
            val history = SignalHistory()
            send(null)
            samples.mapNotNull { sample ->
                val age = now() - sample.time
                if (sample.time < started || age !in 0L until SIGNAL_LIFETIME_NS) return@mapNotNull null
                val signal = history.accept(sample.dbm, sample.time) ?: return@mapNotNull null
                signal to sample.time
            }.collectLatest { (signal, time) ->
                // A batch can arrive near expiry. Never give a delayed report a new five seconds.
                val remaining = SIGNAL_LIFETIME_NS - (now() - time)
                if (remaining > 0) {
                    send(signal)
                    delay((remaining + 999_999L) / 1_000_000L)
                }
                send(null)
            }
        }.distinctUntilChanged()
    }
}
