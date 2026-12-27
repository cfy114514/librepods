package me.kavishdevar.librepods.presentation.screens

import me.kavishdevar.librepods.core.bluetooth.ble.NearbySignal
import me.kavishdevar.librepods.core.bluetooth.ble.NearbySignal.Trend

/**
 * Follow a single meter. Its trend already compares two groups of readings.
 * A sustained rise earns another tick only after another 5 dB of improvement.
 */
internal class NearbySignalCue {
    private var anchor: Int? = null
    private var lastTick: Long? = null

    /** Ignore the existing trend and keep the same rate limit across selections. */
    fun select(current: NearbySignal?) {
        anchor = current?.takeIf { it.trend == Trend.STRONGER }?.dbm
    }

    fun update(signal: NearbySignal?, nowMillis: Long): Boolean {
        if (signal?.trend != Trend.STRONGER) {
            anchor = null
            return false
        }
        anchor?.let { if (signal.dbm - it < 5) return false }

        // Consume even a suppressed step. A later update from the other meter
        // must never play an old tick or leave a vibration queued in the background.
        anchor = signal.dbm
        lastTick?.let { if (nowMillis - it < 1_500L) return false }
        lastTick = nowMillis
        return true
    }
}
