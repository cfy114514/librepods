package me.kavishdevar.librepods.core.bluetooth.aacp

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import kotlin.coroutines.resume
import kotlin.random.Random

// A PendingIntent can outlive the service, the paired device object and even the app process.
private val sessions = AtomicLong(Random.nextLong(1, Long.MAX_VALUE / 2))
internal fun nextControlSession(): Long = sessions.getAndIncrement()

/** One pending or active open per session. Different sessions still serialize teardown. */
internal class ControlAttempts {
    private val claimed = mutableSetOf<Long>()
    private val teardown = Mutex()

    suspend fun open(session: Long, attempt: suspend () -> Boolean): Boolean {
        // A profile broadcast and a BLE observation may race before CONNECTING is visible.
        if (!synchronized(claimed) { claimed.add(session) }) return false
        try {
            return teardown.withLock { attempt() }
        } finally {
            synchronized(claimed) { claimed.remove(session) }
        }
    }
}

/** BluetoothSocket.connect is blocking. Closing the exact socket interrupts the Android call. */
internal suspend fun connectWithin(
    timeoutMillis: Long = 12_000,
    abort: () -> Unit,
    open: () -> Boolean,
): Boolean {
    val aborted = AtomicBoolean()
    fun cancel() {
        if (aborted.compareAndSet(false, true)) runCatching(abort)
    }

    var connected = false
    try {
        connected = withTimeoutOrNull(timeoutMillis) {
            withContext(Dispatchers.IO) {
                suspendCancellableCoroutine { continuation ->
                    continuation.invokeOnCancellation { cancel() }
                    if (!continuation.isActive) return@suspendCancellableCoroutine
                    val result = try {
                        open()
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        false
                    }
                    continuation.resume(result)
                }
            }
        } == true
        return connected
    } finally {
        if (!connected) cancel()
    }
}
