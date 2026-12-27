package me.kavishdevar.librepods.presentation.screens.settings

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import me.kavishdevar.librepods.R
import me.kavishdevar.librepods.media.Copies
import me.kavishdevar.librepods.media.SavedMediaCurves
import me.kavishdevar.librepods.presentation.components.primitives.StyledConfirmationDialog
import me.kavishdevar.librepods.presentation.components.primitives.StyledList
import me.kavishdevar.librepods.presentation.components.primitives.styledListItem

@Composable
internal fun MediaCurveCleanup(copies: SavedMediaCurves) {
    val status by copies.state.collectAsStateWithLifecycle()
    LaunchedEffect(copies) { copies.check() }
    if (status == Copies.UNKNOWN || status == Copies.CHECKING || status == Copies.NONE) return
    Spacer(Modifier.height(16.dp))
    val message = when (status) {
        Copies.READ_ERROR -> R.string.storage_load_failed
        Copies.DELETE_ERROR -> R.string.media_eq_erase_error
        Copies.DELETING -> R.string.media_eq_deleting
        Copies.DELETED -> R.string.media_eq_erased
        else -> null
    }
    if (message != null) {
        val error = status == Copies.READ_ERROR || status == Copies.DELETE_ERROR
        Text(
            stringResource(message),
            Modifier.padding(horizontal = 16.dp, vertical = 8.dp).semantics { liveRegion = LiveRegionMode.Polite },
            style = MaterialTheme.typography.bodyMedium,
            color = if (error) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface
        )
    }
    if (status == Copies.DELETED || status == Copies.DELETING) return
    var confirm by remember(copies) { mutableStateOf(false) }
    val title = stringResource(R.string.media_eq_erase)
    StyledList {
        if (status == Copies.READ_ERROR) {
            styledListItem(contentText = stringResource(R.string.storage_retry), onClick = copies::check)
        } else {
            styledListItem(contentText = title, onClick = { confirm = true })
        }
    }
    StyledConfirmationDialog(
        visible = confirm,
        title = title,
        message = stringResource(R.string.media_eq_erase_message),
        confirmText = title,
        dismissText = stringResource(R.string.cancel),
        onConfirm = {
            confirm = false
            copies.deleteConfirmed()
        },
        onDismiss = { confirm = false }
    )
}
