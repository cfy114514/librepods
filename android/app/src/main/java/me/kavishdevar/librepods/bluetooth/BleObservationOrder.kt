package me.kavishdevar.librepods.bluetooth

import java.util.concurrent.TimeUnit

/** One selected AirPods identity can advertise through multiple rotating addresses. */
internal class BleObservationOrder(timeoutMillis: Long) {
    private val timeoutNanos = TimeUnit.MILLISECONDS.toNanos(timeoutMillis)
    private var newestTimestampNanos: Long? = null

    /** A future timestamp may become valid while the advertisement is being decoded. */
    fun isObsolete(timestampNanos: Long, nowNanos: Long): Boolean =
        timestampNanos < 0 ||
            (timestampNanos <= nowNanos && nowNanos - timestampNanos > timeoutNanos) ||
            newestTimestampNanos?.let { timestampNanos <= it } == true

    fun accept(timestampNanos: Long, nowNanos: Long): Boolean {
        if (timestampNanos > nowNanos || isObsolete(timestampNanos, nowNanos)) return false
        newestTimestampNanos = timestampNanos
        return true
    }

    fun reset() {
        newestTimestampNanos = null
    }
}
