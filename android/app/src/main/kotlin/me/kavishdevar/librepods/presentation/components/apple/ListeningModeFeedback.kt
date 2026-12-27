package me.kavishdevar.librepods.presentation.components.apple

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import me.kavishdevar.librepods.R
import me.kavishdevar.librepods.core.bluetooth.aacp.AACPManager
import me.kavishdevar.librepods.core.bluetooth.aacp.ListeningChange
import me.kavishdevar.librepods.presentation.widgets.listeningLabel

@Composable
internal fun ListeningModeFeedback(controls: AACPManager, session: Long, modifier: Modifier = Modifier) {
    val request by controls.listeningChange.collectAsStateWithLifecycle()
    ListeningModeMessage(request, session, modifier)
}

@Composable
internal fun ListeningModeMessage(request: ListeningChange?, session: Long, modifier: Modifier = Modifier) {
    if (request == null || request.session != session) return
    val message = if (request.waiting) R.string.listening_mode_waiting else R.string.listening_mode_unconfirmed
    Text(
        text = stringResource(message, stringResource(listeningLabel(request.mode))),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurface,
        modifier = modifier.fillMaxWidth().padding(vertical = 6.dp)
            .semantics { liveRegion = LiveRegionMode.Polite }
    )
}
