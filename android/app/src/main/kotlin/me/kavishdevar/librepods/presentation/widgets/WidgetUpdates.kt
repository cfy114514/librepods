package me.kavishdevar.librepods.presentation.widgets

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import me.kavishdevar.librepods.data.DisplayBattery
import me.kavishdevar.librepods.data.ListeningTarget
import java.util.concurrent.atomic.AtomicBoolean

/** A service may stop mid-render. Publish the offline frame after that write,
 * unless a replacement service already owns the launcher. */
internal class WidgetPublisher<T : Any>(
    private val service: StateFlow<T?>,
    private val appScope: CoroutineScope,
    private val showOffline: () -> Unit
) {
    private val writer = Mutex()

    suspend fun publish(owner: T?, render: suspend () -> Unit) {
        writer.withLock {
            if (service.value === owner) render()
        }
    }

    fun redrawOffline() {
        appScope.launch { publish(null) { showOffline() } }
    }
}

/** Keep only the values that affect the launcher. Never retain bitmaps, intents or a Context. */
internal class WidgetUpdates {
    private val requests = Channel<Unit>(Channel.CONFLATED)
    private val redraw = AtomicBoolean()
    private var batteries = emptyMap<Int, List<DisplayBattery>>()
    private var controls = emptyMap<Int, ListeningTarget?>()
    private var lastPhone: DisplayBattery? = null

    fun request(force: Boolean = false) {
        // A battery tick conflated with a launcher restore must not cancel the restore.
        if (force) redraw.set(true)
        requests.trySend(Unit)
    }

    fun close() = requests.close()

    suspend fun collect(render: suspend () -> Unit) {
        for (request in requests) {
            if (redraw.getAndSet(false)) clear()
            render()
        }
    }

    // All operations on the previous frame run in the single consumer above.
    fun clear() {
        controls = emptyMap()
        clearBatteries()
    }

    fun clearBatteries() {
        batteries = emptyMap()
        lastPhone = null
    }

    fun listening(
        ids: IntArray,
        target: (Int) -> ListeningTarget?,
        publish: (Int, ListeningTarget?) -> Unit
    ) {
        val next = ids.associateWith { id ->
            // Wearing the earbuds affects tile arbitration, but never a pinned widget.
            target(id)?.let { if (it.inEar) it.copy(inEar = false) else it }
        }
        for ((id, value) in next) {
            // null is a real, clickable offline widget. Each command belongs to one id.
            if (id !in controls || controls[id] != value) publish(id, value)
        }
        controls = next
    }

    fun battery(
        ids: IntArray,
        phone: DisplayBattery?,
        readings: (Int) -> List<DisplayBattery>,
        publish: (IntArray, List<DisplayBattery>) -> Unit
    ) {
        val next = ids.associateWith(readings)
        val groups = mutableMapOf<List<DisplayBattery>, MutableList<Int>>()
        for ((id, cells) in next) {
            if (phone != lastPhone || batteries[id] != cells) {
                groups.getOrPut(cells) { mutableListOf() }.add(id)
            }
        }
        for ((cells, widgets) in groups) publish(widgets.toIntArray(), cells)
        // Advance only after delivery. If the launcher call fails, retry on the next tick.
        batteries = next
        lastPhone = phone
    }
}
