package me.kavishdevar.librepods.core.bluetooth.aacp

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/** A requested mode is never the source of the selected mode. Only the headphones supply that. */
data class ListeningChange(val session: Long, val mode: Int, val waiting: Boolean)

/**
 * One outstanding choice per connection. AACP reports have no request identifier,
 * so a matching report clears the hint without attributing the change to a tap.
 */
internal class ListeningChanges(private val now: () -> Long) {
    class Request(val session: Long, val mode: Int, val started: Long)

    private val state = MutableStateFlow<ListeningChange?>(null)
    val changes = state.asStateFlow()
    private var scope: CoroutineScope? = null
    private var owner = 0L
    private var active: Request? = null
    private var timer: Job? = null

    @Synchronized fun open(session: Long, worker: CoroutineScope) {
        close()
        owner = session
        scope = worker
    }

    @Synchronized fun close() {
        scope = null
        clear()
    }

    @Synchronized fun request(session: Long, mode: Int): Request? {
        val worker = scope ?: return null
        if (owner != session || !worker.isActive || mode !in 1..4) return null
        val previous = state.value
        if (previous?.mode == mode && previous.waiting) return null
        val choice = Request(session, mode, now())
        timer?.cancel()
        active = choice
        state.value = ListeningChange(session, mode, waiting = true)
        timer = worker.launch(start = CoroutineStart.UNDISPATCHED) {
            delay(RESPONSE_MS)
            unconfirmed(choice)
            delay(12_000L)
            synchronized(this@ListeningChanges) {
                if (active === choice) clear()
            }
        }
        return choice
    }

    /** Check again at the writer. A blocked queue or device sleep can outlive a choice. */
    @Synchronized fun canSend(choice: Request): Boolean {
        if (active !== choice || state.value?.waiting != true) return false
        if (now() - choice.started in 0L until RESPONSE_MS) return true
        unconfirmed(choice)
        return false
    }

    @Synchronized fun unconfirmed(choice: Request) {
        if (active === choice) state.value = state.value?.copy(waiting = false)
    }

    @Synchronized fun report(session: Long, mode: Int) {
        if (session == owner && mode == active?.mode) clear()
    }

    @Synchronized fun clearFor(session: Long) {
        if (owner == session) clear()
    }

    private fun clear() {
        active = null
        timer?.cancel()
        timer = null
        state.value = null
    }

    private companion object {
        const val RESPONSE_MS = 4_000L
    }
}
