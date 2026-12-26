package me.kavishdevar.librepods.services

import android.os.SystemClock
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import me.kavishdevar.librepods.core.data.StemAction
import me.kavishdevar.librepods.core.data.apple.AppleMotionReport
import me.kavishdevar.librepods.core.data.apple.HeadMediaActions
import me.kavishdevar.librepods.core.utils.MediaGestureReader

/** Main-thread session owned by one visible preview. It subscribes to the
 * existing stream and never requests motion or keeps the service alive. */
internal class HeadMediaSession(
    val actions: HeadMediaActions,
    private val reports: StateFlow<AppleMotionReport?>,
    private val interrupted: Flow<Boolean>,
    private val current: () -> Boolean,
    private val send: (StemAction, Long, () -> Boolean) -> Boolean,
    private val clock: () -> Long = SystemClock::elapsedRealtime
) {
    private var reader: Job? = null
    private var stopped = false

    fun stop() {
        stopped = true
        reader?.cancel()
    }

    private fun valid() = !stopped && current()

    suspend fun listen(onSent: (StemAction) -> Unit) = coroutineScope {
        if (reader != null || !actions.directions.enabled || !valid()) return@coroutineScope
        val pattern = MediaGestureReader(actions)
        // StateFlow replays a sample from before the user pressed Start.
        val job = launch(start = CoroutineStart.UNDISPATCHED) {
            reports.drop(1).first { report ->
                if (!valid() || report == null) return@first true
                val now = clock()
                val action = pattern.accept(report, now) ?: return@first false
                if (!send(action, now, ::valid)) return@first true
                if (valid()) onSent(action)
                !valid()
            }
        }
        reader = job
        val watcher = launch(start = CoroutineStart.UNDISPATCHED) {
            interrupted.first { it }
            stop()
        }
        try {
            job.join()
        } finally {
            watcher.cancel()
            stop()
            reader = null
        }
    }
}
