package me.kavishdevar.librepods

import java.util.PriorityQueue
import kotlin.coroutines.CoroutineContext
import kotlin.coroutines.resume
import kotlinx.coroutines.CancellableContinuation
import kotlinx.coroutines.Delay
import kotlinx.coroutines.DisposableHandle
import kotlinx.coroutines.InternalCoroutinesApi

/** A test can make the timeout ready, replace its owner, then deliver the queued continuation. */
@OptIn(InternalCoroutinesApi::class)
internal class VirtualTimeDispatcher : QueuedTestDispatcher(100, "Unexpected timer retry loop"), Delay {
    private class Event(val at: Long, val order: Long, val block: Runnable)
    private val events = PriorityQueue(compareBy<Event>({ it.at }, { it.order }))
    private var nextOrder = 0L
    var now = 0L
        private set
    val pendingDelays get() = events.size

    private fun schedule(delay: Long, block: Runnable): DisposableHandle {
        val event = Event(now + delay, nextOrder++, block)
        events.add(event)
        return DisposableHandle { events.remove(event) }
    }

    override fun scheduleResumeAfterDelay(timeMillis: Long, continuation: CancellableContinuation<Unit>) {
        val event = schedule(timeMillis, Runnable { continuation.resume(Unit) })
        continuation.invokeOnCancellation { event.dispose() }
    }
    override fun invokeOnTimeout(timeMillis: Long, block: Runnable, context: CoroutineContext) = schedule(timeMillis, block)

    fun queueDueAt(time: Long) {
        now = time
        var delivered = 0
        while (events.peek()?.let { it.at <= now } == true) {
            check(++delivered <= 100) { "Unexpected timer retry loop" }
            events.remove().block.run()
        }
    }
    fun advanceTo(time: Long) {
        drain()
        var steps = 0
        while (events.peek()?.let { it.at <= time } == true) {
            check(++steps <= 100) { "Unexpected timer retry loop" }
            queueDueAt(events.element().at)
            drain()
        }
        now = time
    }
    fun advanceBy(milliseconds: Long) = advanceTo(now + milliseconds)
    fun resumePendingDelays() { events.maxOfOrNull { it.at }?.let(::queueDueAt) }
}
