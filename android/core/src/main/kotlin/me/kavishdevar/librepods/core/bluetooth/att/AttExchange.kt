package me.kavishdevar.librepods.core.bluetooth.att

import java.io.Closeable
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import kotlin.coroutines.resume
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import me.kavishdevar.librepods.bluetooth.NativeAtt
import me.kavishdevar.librepods.core.devices.AirPodsModel
import me.kavishdevar.librepods.core.devices.AirPodsSpecs
import me.kavishdevar.librepods.core.devices.BaseCapability
import me.kavishdevar.librepods.data.decodeHearingSettings

enum class ATTHandle(val value: Int) {
    TRANSPARENCY(0x18),
    LOUD_SOUND_REDUCTION(0x1B),
    HEARING_AID(0x2A);

    fun supportedBy(model: AirPodsModel): Boolean {
        if (model == AirPodsModel.UNKNOWN) return false
        val capabilities = AirPodsSpecs.getSpec(model).baseCapabilities
        return when (this) {
            HEARING_AID -> BaseCapability.HEARING_AID in capabilities
            LOUD_SOUND_REDUCTION -> BaseCapability.LOUD_SOUND_REDUCTION in capabilities
            TRANSPARENCY -> model == AirPodsModel.AIRPODS_PRO_1 || BaseCapability.HEARING_AID in capabilities
        }
    }

    internal fun accepts(value: ByteArray): Boolean = when (this) {
        LOUD_SOUND_REDUCTION -> value.size == 1 && value[0].toInt() in 0..1
        else -> decodeHearingSettings(this, value) != null
    }
}

enum class AttStatus { READING, READY, SAVING, UNAVAILABLE, CHANGED, UNVERIFIED }

class AttReading internal constructor(
    val status: AttStatus,
    private val data: ByteArray? = null,
    val verifiedWrite: Boolean = false
) {
    fun bytes(): ByteArray? = data?.copyOf()
    val busy get() = status == AttStatus.READING || status == AttStatus.SAVING
}

internal interface AttChannel : Closeable {
    fun connect()
    fun send(request: ByteArray)
    fun receive(buffer: ByteArray): Int
}

/**
 * Only one request can be outstanding on each short-lived channel. ATT read responses have no
 * handle, so a timed out channel is never reused. Closing it also interrupts blocking Android I/O.
 */
internal class AttExchange(private val open: () -> AttChannel) {
    private class Session(private val delegate: AttChannel) : AttChannel by delegate {
        private val closed = CountDownLatch(1)

        fun awaitReadback(ms: Long) = !closed.await(ms, TimeUnit.MILLISECONDS)

        override fun close() {
            closed.countDown()
            delegate.close()
        }
    }

    private val active = AtomicReference<Session?>()

    fun disconnect() {
        active.getAndSet(null)?.let { runCatching { it.close() } }
    }

    suspend fun exchange(
        handle: ATTHandle,
        baseline: ByteArray?,
        update: ByteArray?,
        timeoutMillis: Long = 4_000L,
        valid: () -> Boolean
    ): AttReading {
        val failed = AttReading(if (update == null) AttStatus.UNAVAILABLE else AttStatus.UNVERIFIED)
        if (update != null && (baseline == null || !handle.accepts(update) || update.size != baseline.size)) {
            return failed
        }
        return withTimeoutOrNull(timeoutMillis) {
            withContext(Dispatchers.IO) {
                suspendCancellableCoroutine { continuation ->
                    val channel = try {
                        if (valid()) Session(open()) else null
                    } catch (_: Exception) { null }
                    if (channel == null || !active.compareAndSet(null, channel)) {
                        runCatching { channel?.close() }
                        continuation.resume(failed)
                        return@suspendCancellableCoroutine
                    }
                    fun close() {
                        if (active.compareAndSet(channel, null)) runCatching { channel.close() }
                    }
                    continuation.invokeOnCancellation { close() }
                    val result = try {
                        transfer(channel, handle, baseline, update) {
                            continuation.isActive && active.get() === channel && valid()
                        }
                    } catch (_: Exception) {
                        null
                    } finally {
                        close()
                    }
                    continuation.resume(result ?: failed)
                }
            }
        } ?: failed
    }

    private fun transfer(
        channel: Session,
        handle: ATTHandle,
        baseline: ByteArray?,
        update: ByteArray?,
        valid: () -> Boolean
    ): AttReading? {
        if (!valid()) return null
        channel.connect()
        val buffer = ByteArray(517)

        fun request(value: ByteArray?): ByteArray? {
            val request = NativeAtt.encodeRequest(handle.value, value)
            val response: Byte = if (value == null) 0x0B else 0x13
            if (!valid()) return null
            channel.send(request)
            repeat(8) {
                val size = channel.receive(buffer)
                if (!valid() || size !in 1..buffer.size) return null
                val frame = NativeAtt.route(buffer, size)
                if (frame.notificationHandle != -1) return@repeat
                if (!frame.matchesReply(response, request.first()) || buffer[0] != response) return null
                if (value != null) return if (size == 1) value else null
                return buffer.copyOfRange(1, size).takeIf(handle::accepts)
            }
            return null
        }

        val before = request(null) ?: return null
        if (update == null) return AttReading(AttStatus.READY, before)
        if (!before.contentEquals(baseline)) return AttReading(AttStatus.CHANGED)
        if (before.contentEquals(update)) return AttReading(AttStatus.READY, before)
        request(update) ?: return null
        // Some hearing profiles are published after the acknowledgement, one
        // ear at a time. Repeat only valid reads, never the write. The original
        // transaction deadline covers all waits and the exact frame must match.
        var verified = request(null) ?: return null
        if (handle == ATTHandle.HEARING_AID) {
            for (waitMs in longArrayOf(250, 500, 1_000)) {
                if (verified.contentEquals(update)) break
                if (!valid() || !channel.awaitReadback(waitMs)) return null
                verified = request(null) ?: return null
            }
        }
        if (!verified.contentEquals(update)) return null
        return AttReading(AttStatus.READY, verified, verifiedWrite = true)
    }
}
