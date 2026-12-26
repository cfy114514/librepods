package me.kavishdevar.librepods.presentation.components.primitives

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import kotlinx.coroutines.delay

/** A local preference changes immediately in the control and is coalesced
 * before reaching storage. Rendering or receiving an update is never an edit. */
internal class PreferenceEdit<T : Any>(initial: T, private var save: (T) -> Unit) {
    private var reported = initial
    private var submitted = initial
    var value by mutableStateOf(initial)
        private set
    var pending by mutableStateOf<T?>(null)
        private set

    fun change(next: T) {
        value = next
        pending = next.takeUnless { it == submitted }
    }

    fun refresh(stored: T, onSave: (T) -> Unit) {
        save = onSave
        if (stored == reported) return
        reported = stored
        // Our last write can arrive after a new drag has already begun.
        if (stored == submitted) return
        submitted = stored
        value = stored
        pending = null
    }

    fun flush() {
        val next = pending ?: return
        pending = null
        submitted = next
        save(next)
    }
}

@Composable
internal fun <T : Any> rememberPreferenceEdit(
    stored: T,
    delayMs: Long,
    owner: Any? = Unit,
    save: (T) -> Unit
): PreferenceEdit<T> {
    val edit = remember(owner) { PreferenceEdit(stored, save) }
    val currentOwner by rememberUpdatedState(owner)
    SideEffect { edit.refresh(stored, save) }
    val requested = edit.pending
    LaunchedEffect(edit, requested) {
        if (owner == null || requested == null) return@LaunchedEffect
        delay(delayMs)
        if (currentOwner == owner && requested == edit.pending) edit.flush()
    }
    LifecycleEventEffect(Lifecycle.Event.ON_PAUSE) {
        if (owner != null && currentOwner == owner) edit.flush()
    }
    DisposableEffect(edit) {
        onDispose {
            if (owner != null && currentOwner == owner) edit.flush()
        }
    }
    return edit
}
