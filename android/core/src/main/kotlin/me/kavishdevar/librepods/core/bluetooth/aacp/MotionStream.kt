package me.kavishdevar.librepods.core.bluetooth.aacp

import me.kavishdevar.librepods.core.data.apple.BuddyState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import me.kavishdevar.librepods.core.bluetooth.aacp.rtbuddy.proto.SensorServiceType
import me.kavishdevar.librepods.core.devices.AirPodsModel
import me.kavishdevar.librepods.core.devices.AppleMetadata
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds

internal enum class MotionConsumer { PREVIEW, CALL }

/** Accessed under the connection lock, with one IO collector per control socket. */
internal class MotionStream(
    private val elapsedMs: () -> Long = { System.nanoTime() / 1_000_000 }
) {
    private companion object { const val TIMEOUT_MS = 5_000L }

    class Request(val service: Int, val interval: Duration) {
        @Volatile var lastReportMs = Long.MIN_VALUE
        @Volatile var writeFailed = false

        fun remainingMs(now: Long): Long {
            val last = lastReportMs
            if (last == Long.MIN_VALUE) return 0L
            return TIMEOUT_MS - (now - last).coerceAtLeast(0L)
        }
    }

    private val consumers = mutableSetOf<MotionConsumer>()
    private var discovered: Int? = null
    private val request = MutableStateFlow<Request?>(null)
    val current: Request? get() = request.value
    val active get() = current != null
    val previewState: BuddyState
        get() = when {
            !active || MotionConsumer.PREVIEW !in consumers -> BuddyState.INACTIVE
            current?.lastReportMs == Long.MIN_VALUE -> BuddyState.WAITING
            else -> BuddyState.ACTIVE
        }

    fun received() {
        current?.lastReportMs = elapsedMs()
    }

    fun updatePreviewInterval(interval: Duration) {
        if (MotionConsumer.PREVIEW !in consumers) return
        request.value?.let { change(it.service, interval.coerceIn(10.milliseconds, 200.milliseconds)) }
    }

    fun subscribe(who: MotionConsumer, enabled: Boolean, metadata: AppleMetadata, interval: Duration) {
        if (enabled) consumers.add(who) else consumers.remove(who)
        if (consumers.isEmpty()) {
            request.value = null
            return
        }
        val service = discovered ?: request.value?.service ?: when (metadata.model) {
            AirPodsModel.AIRPODS_5, AirPodsModel.AIRPODS_5_WCC -> SensorServiceType.CMA_COMMAND.number
            else -> if ((metadata.firmwareMajor ?: 8) >= 8) SensorServiceType.DEVMOTION6.number
                else SensorServiceType.ACTIVITY.number
        }
        change(service, interval.coerceIn(10.milliseconds, 200.milliseconds))
    }

    fun discover(service: Int) {
        if (service !in 1..255) return
        discovered = service
        request.value?.let { change(service, it.interval) }
    }

    fun accepts(service: Int): Boolean {
        val current = request.value ?: return false
        return service == current.service || (discovered == null && service in 14..16)
    }

    private fun change(service: Int, interval: Duration) {
        val previous = request.value
        if (previous?.service != service || previous.interval != interval) {
            request.value = Request(service, interval)
        }
    }

    fun releaseIfStalled(owner: Request): Boolean {
        // Recheck under the connection lock. A report may have won the race with the timeout.
        if (request.value !== owner) return false
        if (!owner.writeFailed && owner.remainingMs(elapsedMs()) > 0) return false
        consumers.clear()
        request.value = null
        return true
    }

    fun start(scope: CoroutineScope, send: (Int, Duration) -> Boolean, failed: (Request) -> Unit) {
        scope.launch {
            var started: Int? = null
            request.collectLatest { next ->
                val old = started
                if (old != null && old != next?.service) {
                    send(old, Duration.ZERO)
                    started = null
                }
                if (next == null) return@collectLatest
                if (!send(next.service, next.interval)) {
                    next.writeFailed = true
                    failed(next)
                    return@collectLatest
                }
                started = next.service
                // Watch the whole subscription, including a stream that goes quiet after startup.
                var wait = TIMEOUT_MS
                while (request.value === next) {
                    delay(wait)
                    wait = next.remainingMs(elapsedMs())
                    if (wait <= 0) {
                        failed(next)
                        wait = TIMEOUT_MS
                    }
                }
            }
        }
    }
}
