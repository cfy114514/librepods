package me.kavishdevar.librepods.utils

import java.io.Closeable
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive

/** One worker and one dirty flag. Requests do not extend the coalescing window. */
internal class CoalescedWorkSession(
    dispatcher: CoroutineDispatcher,
    windowMillis: Long = 100,
    pause: suspend (Long) -> Unit = { delay(it) },
    onError: (Exception) -> Unit = {},
    work: () -> Unit
) : Closeable {
    init { require(windowMillis >= 0) }
    private val worker = ConflatedWorker<Unit>(dispatcher) { pending ->
        for (request in pending) {
            pause(windowMillis)
            pending.tryReceive() // Work reads current state, including updates received during the wait.
            if (!isActive) break
            try {
                work()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                onError(error)
            }
        }
    }
    fun request(): Boolean = worker.offer(Unit)
    override fun close() = worker.close()
}
