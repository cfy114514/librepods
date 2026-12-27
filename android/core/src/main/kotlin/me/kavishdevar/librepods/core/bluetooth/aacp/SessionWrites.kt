package me.kavishdevar.librepods.core.bluetooth.aacp

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/** Once an unconfirmed edit rolls back on screen, a blocked writer must drop it too. */
const val LEVEL_CONFIRMATION_MS = 750L

/** One consumer per connection. Only adjacent edits with the same non-null key can merge. */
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

    /** Called by the sole writer after dequeue. Only an adjacent slider edit
     * replaces one in flight. Never reorder across a discrete command. */
    fun canFinish(slider: Any): Boolean = synchronized(pending) {
        worker.isActive && pending.firstOrNull()?.slider != slider
    }

    fun offer(expected: Long, slider: Any? = null, send: () -> Unit): Boolean = synchronized(pending) {
        if (expected != session || !worker.isActive) return false
        if (slider != null && pending.lastOrNull()?.slider == slider) pending.removeLast()
        if (pending.size >= 64) return false
        pending.addLast(Pending(slider, send))
        wake.trySend(Unit).isSuccess
    }
}
