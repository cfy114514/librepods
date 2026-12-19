package me.kavishdevar.librepods.utils

import java.io.Closeable
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.ReceiveChannel
import kotlinx.coroutines.launch

/** Owns the conflated channel and cancels both the worker and its children on close. */
internal open class ConflatedWorker<T>(
    dispatcher: CoroutineDispatcher, consume: suspend CoroutineScope.(ReceiveChannel<T>) -> Unit
) : Closeable {
    val scope = CoroutineScope(SupervisorJob() + dispatcher)
    private val pending = Channel<T>(Channel.CONFLATED)

    init { scope.launch { consume(pending) } }
    fun offer(sample: T) = pending.trySend(sample).isSuccess

    override fun close() {
        pending.cancel()
        scope.cancel()
    }
}

/** Run the callback once for the most recent pending sample. */
internal class ConflatedCallbackSession<T>(dispatcher: CoroutineDispatcher, consume: (T) -> Unit) :
    ConflatedWorker<T>(dispatcher, { samples -> for (sample in samples) consume(sample) })
