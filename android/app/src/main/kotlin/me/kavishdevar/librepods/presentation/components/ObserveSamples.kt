package me.kavishdevar.librepods.presentation.components

import android.os.SystemClock
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import me.kavishdevar.librepods.utils.ObservationSampler

@Composable
internal fun <T> observeSamples(
    observer: ObservationSampler<T>, lifecycle: Lifecycle, intervalMillis: Long, enabled: Boolean = true,
    onStop: () -> Unit, read: () -> T, display: suspend (Flow<Long>) -> Unit,
): () -> Unit {
    val scope = rememberCoroutineScope()
    val currentRead by rememberUpdatedState(read)
    val reset by rememberUpdatedState(onStop)
    fun request(minimumInterval: Long) {
        if (enabled && lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED))
            observer.refresh(scope, SystemClock::elapsedRealtime, minimumInterval, currentRead)
    }
    DisposableEffect(observer, lifecycle) {
        val events = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP || event == Lifecycle.Event.ON_DESTROY) {
                observer.stop()
                reset()
            }
        }
        lifecycle.addObserver(events)
        onDispose { lifecycle.removeObserver(events); observer.close() }
    }
    LaunchedEffect(observer, lifecycle, enabled) {
        if (!enabled) return@LaunchedEffect
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            if (!observer.start()) return@repeatOnLifecycle
            val clock = MutableStateFlow(SystemClock.elapsedRealtime())
            launch { display(clock) }
            try {
                while (isActive) {
                    clock.value = SystemClock.elapsedRealtime()
                    request(intervalMillis)
                    delay(intervalMillis)
                }
            } finally {
                observer.stop()
            }
        }
    }
    return { request(0) }
}
