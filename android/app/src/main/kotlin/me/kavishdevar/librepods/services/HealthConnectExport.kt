package me.kavishdevar.librepods.services

import androidx.health.connect.client.records.HeartRateRecord
import androidx.health.connect.client.records.metadata.Device
import androidx.health.connect.client.records.metadata.Metadata
import java.time.ZoneId
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.ChannelResult
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.buffer
import kotlinx.coroutines.flow.produceIn
import kotlinx.coroutines.selects.onTimeout
import kotlinx.coroutines.selects.select
import kotlinx.coroutines.withTimeoutOrNull
import me.kavishdevar.librepods.core.data.heartrate.HeartRateSample
import kotlin.time.Duration
import kotlin.time.toJavaInstant

internal data class HeartRateWrite(val sample: HeartRateSample, val interval: Duration)

internal fun HeartRateWrite.toHealthRecord(zone: ZoneId = ZoneId.systemDefault()): HeartRateRecord {
    val observed = sample.timestamp.toJavaInstant()
    val end = observed.plusMillis(1)
    val start = end.minusMillis(interval.inWholeMilliseconds.coerceAtLeast(1))
    return HeartRateRecord(
        startTime = start,
        endTime = end,
        startZoneOffset = zone.rules.getOffset(start),
        endZoneOffset = zone.rules.getOffset(end),
        samples = listOf(HeartRateRecord.Sample(time = observed, beatsPerMinute = sample.bpm.toLong())),
        metadata = Metadata.autoRecorded(device = Device(type = Device.TYPE_HEARABLE))
    )
}

internal class HealthConnectExport(
    private val canWrite: suspend () -> Boolean,
    private val write: suspend (List<HeartRateWrite>) -> Unit,
    private val unavailable: () -> Unit,
    private val now: () -> Long,
    private val permissionChangedAt: () -> Long
) {
    /** One writer per paired device. No history is read or queued on disk.
     * A null reading ends a measurement. Cancelling the owner discards the tail. */
    @OptIn(ExperimentalCoroutinesApi::class)
    suspend fun collect(readings: Flow<HeartRateWrite?>) = coroutineScope {
        val source = readings.buffer(32).produceIn(this)
        val pending = ArrayList<HeartRateWrite>(MAX_READINGS)
        var changedAt = permissionChangedAt()
        var retryAt = 0L
        var failureDelay = INITIAL_BACKOFF_MS
        var deadline = 0L

        fun observeAccess() {
            val change = permissionChangedAt()
            if (change == changedAt) return
            changedAt = change
            retryAt = 0L
            failureDelay = INITIAL_BACKOFF_MS
            pending.clear()
        }

        // Check before taking the first reading and before committing the batch.
        // A permission activity can invalidate even an in-flight permission check.
        suspend fun authorized(batch: List<HeartRateWrite>? = null): Boolean {
            val result = try {
                withTimeoutOrNull(PROVIDER_TIMEOUT_MS) {
                    if (!canWrite() || permissionChangedAt() != changedAt) return@withTimeoutOrNull false
                    currentCoroutineContext().ensureActive()
                    if (batch != null) write(batch)
                    true
                }
            } catch (_: Exception) {
                // Propagate owner cancellation, but allow a cancelled provider
                // request to recover on a later reading.
                currentCoroutineContext().ensureActive()
                null
            }
            // A failed write may already have committed. Never replay the batch.
            when (result) {
                null -> {
                    unavailable()
                    retryAt = now() + failureDelay
                    failureDelay = (failureDelay * 2).coerceAtMost(MAX_BACKOFF_MS)
                }
                false -> retryAt = now() + MAX_BACKOFF_MS
                true -> if (batch != null) failureDelay = INITIAL_BACKOFF_MS
            }
            return result == true
        }

        suspend fun flush() {
            observeAccess()
            if (pending.isEmpty()) return
            authorized(pending.toList())
            pending.clear()
        }

        while (true) {
            // Wait indefinitely when idle. Select keeps a reading arriving at
            // the deadline in the channel if the timer wins.
            val received = if (pending.isEmpty()) source.receiveCatching() else select<ChannelResult<HeartRateWrite?>?> {
                onTimeout(deadline - now()) { null }
                source.onReceiveCatching { it }
            }
            if (received == null) {
                flush()
                continue
            }
            if (received.isClosed) {
                received.exceptionOrNull()?.let { throw it }
                flush()
                break
            }
            val next = received.getOrNull()
            if (next == null) {
                flush()
                continue
            }
            if (pending.isNotEmpty() && now() >= deadline) flush()
            observeAccess()
            val time = next.sample.receivedElapsedMillis ?: continue
            if (time <= changedAt || time < retryAt || time > now()) continue
            if (pending.isEmpty()) {
                if (!authorized()) continue
                deadline = time + MAX_WAIT_MS
            }
            pending += next
            if (pending.size >= MAX_READINGS) flush()
        }
    }

    private companion object {
        const val MAX_READINGS = 15
        const val MAX_WAIT_MS = 15_000L
        const val INITIAL_BACKOFF_MS = 5_000L
        const val MAX_BACKOFF_MS = 60_000L
        const val PROVIDER_TIMEOUT_MS = 5_000L
    }
}
