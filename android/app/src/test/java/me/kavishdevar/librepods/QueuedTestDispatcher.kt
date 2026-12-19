package me.kavishdevar.librepods

import kotlin.coroutines.CoroutineContext
import kotlinx.coroutines.CoroutineDispatcher

internal open class QueuedTestDispatcher(
    private val maxTasksPerDrain: Int = 1000,
    private val limitMessage: String = "Check failed.",
) : CoroutineDispatcher() {
    private val pending = ArrayDeque<Runnable>()
    val queuedTasks: Int get() = pending.size
    var running = false
        private set

    override fun dispatch(context: CoroutineContext, block: Runnable) {
        pending.addLast(block)
    }

    fun drain() {
        var remaining = maxTasksPerDrain
        running = true
        try {
            while (pending.isNotEmpty()) {
                check(remaining-- > 0) { limitMessage }
                pending.removeFirst().run()
            }
        } finally {
            running = false
        }
    }
}
