package me.kavishdevar.librepods.core.bluetooth.aacp

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/** One consumer for the UI commands of a single connection. Only adjacent slider edits can merge. */
internal class SessionWrites(scope: CoroutineScope, private val session: Long) {
    private class Pending(val slider: Any?, val send: () -> Unit)
    private val pending = ArrayDeque<Pending>()
    private val wake = Channel<Unit>(Channel.CONFLATED)
    private val worker = scope.launch {
        for (signal in wake) {
            while (isActive) {
                val write = synchronized(pending) { pending.removeFirstOrNull() } ?: break
                write.send()
            }
        }
    }

    init {
        worker.invokeOnCompletion {
            synchronized(pending) { pending.clear() }
            wake.cancel()
        }
    }

    fun offer(expected: Long, slider: Any? = null, send: () -> Unit): Boolean = synchronized(pending) {
        if (expected != session || !worker.isActive) return false
        if (slider != null && pending.lastOrNull()?.slider == slider) pending.removeLast()
        if (pending.size >= 64) return false
        pending.addLast(Pending(slider, send))
        wake.trySend(Unit).isSuccess
    }
}
