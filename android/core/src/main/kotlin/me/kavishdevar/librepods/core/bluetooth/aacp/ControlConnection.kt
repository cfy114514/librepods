package me.kavishdevar.librepods.core.bluetooth.aacp

import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import kotlin.coroutines.resume
import kotlin.random.Random
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

// A PendingIntent can outlive the service, the paired device object and even the app process.
private val sessions = AtomicLong(Random.nextLong(1, Long.MAX_VALUE / 2))
internal fun nextControlSession(): Long = sessions.getAndIncrement()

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
