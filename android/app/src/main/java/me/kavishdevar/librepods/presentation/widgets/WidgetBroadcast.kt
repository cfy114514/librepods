package me.kavishdevar.librepods.presentation.widgets

import android.content.BroadcastReceiver
import android.util.Log
import java.io.Closeable
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import me.kavishdevar.librepods.services.DeferredRegistration

/** Keeps a widget broadcast alive for its batch, up to the receiver deadline. */
internal class WidgetBroadcast<T>(
    val ticket: T,
    private val expire: (T) -> Unit,
    tag: String,
    finishError: String
) : Closeable {
    private companion object {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    }
    private val closed = AtomicBoolean()
    private val pending = AtomicReference<BroadcastReceiver.PendingResult?>()
    private val timeout = AtomicReference<Job?>()
    private val registration = DeferredRegistration {
        pending.getAndSet(null)?.let { result ->
            scope.launch { runCatching { result.finish() }.onFailure { Log.w(tag, finishError, it) } }
        }
    }

    fun attach(result: BroadcastReceiver.PendingResult?) {
        pending.set(result)
        registration.didRegister()
        val job = scope.launch(start = CoroutineStart.LAZY) {
            delay(8000)
            expire(ticket)
        }
        timeout.set(job)
        if (closed.get()) timeout.getAndSet(null)?.cancel() else job.start()
    }

    override fun close() {
        if (closed.compareAndSet(false, true)) {
            timeout.getAndSet(null)?.cancel()
            registration.close()
        }
    }
}
