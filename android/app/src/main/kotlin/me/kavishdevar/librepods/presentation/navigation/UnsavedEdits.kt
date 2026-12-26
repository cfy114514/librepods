package me.kavishdevar.librepods.presentation.navigation

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import me.kavishdevar.librepods.R

internal val LocalEdits = compositionLocalOf<UnsavedEdits?> { null }

/** The pending action belongs to one visible destination and is never persisted. */
internal class UnsavedEdits {
    private val editors = mutableSetOf<Any>()
    var confirmation by mutableStateOf<(() -> Unit)?>(null)
        private set

    fun register(): () -> Unit {
        val id = Any()
        editors.add(id)
        return { editors.remove(id) }
    }

    fun canLeave(action: () -> Unit): Boolean {
        if (editors.isEmpty()) return true
        if (confirmation == null) confirmation = action
        return false
    }

    fun resolve(discard: Boolean) {
        val action = confirmation
        confirmation = null
        if (discard) action?.invoke()
    }
}

@Composable
internal fun ProtectEdits(dirty: Boolean) {
    val edits = LocalEdits.current ?: return
    if (dirty && LocalIsCurrentEntry.current) {
        DisposableEffect(edits) { onDispose(edits.register()) }
    }
}

@Composable
internal fun DiscardChangesDialog(edits: UnsavedEdits) {
    if (edits.confirmation == null) return
    AlertDialog(
        onDismissRequest = { edits.resolve(false) },
        title = { Text(stringResource(R.string.navigation_discard_title)) },
        text = { Text(stringResource(R.string.navigation_discard_detail)) },
        confirmButton = {
            TextButton(onClick = { edits.resolve(true) }) { Text(stringResource(R.string.navigation_discard)) }
        },
        dismissButton = {
            TextButton(onClick = { edits.resolve(false) }) { Text(stringResource(R.string.cancel)) }
        }
    )
}
