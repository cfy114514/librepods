package me.kavishdevar.librepods.presentation.screens.apple

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import me.kavishdevar.librepods.R
import me.kavishdevar.librepods.core.bluetooth.aacp.ControlRequest
import me.kavishdevar.librepods.core.bluetooth.aacp.ControlUpdate
import me.kavishdevar.librepods.core.bluetooth.aacp.ControlUpdateStatus
import me.kavishdevar.librepods.core.bluetooth.aacp.MicrophoneMode
import me.kavishdevar.librepods.core.bluetooth.aacp.microphoneMode
import me.kavishdevar.librepods.presentation.components.ControlUpdateAction
import me.kavishdevar.librepods.presentation.components.primitives.StyledList
import me.kavishdevar.librepods.presentation.components.primitives.StyledScaffold
import me.kavishdevar.librepods.presentation.components.primitives.styledListItem
import me.kavishdevar.librepods.presentation.viewmodel.AppleViewModel

@get:StringRes
internal val MicrophoneMode.label get() = when (this) {
    MicrophoneMode.AUTOMATIC -> R.string.microphone_automatic
    MicrophoneMode.RIGHT -> R.string.microphone_always_right
    MicrophoneMode.LEFT -> R.string.microphone_always_left
}

@Composable
fun MicrophoneSettingsRoute(viewModel: AppleViewModel, navigateBack: (() -> Unit)?) {
    val uiState by viewModel.uiState.collectAsState()
    val update by viewModel.controls.controlUpdates.collectAsState()
    val session = viewModel.currentControlSession()
    val scope = rememberCoroutineScope()
    MicrophoneSettingsScreen(
        navigateBack, session, uiState.state.microphoneMode(session), update
    ) { owner, previous, requested ->
        scope.launch { viewModel.controls.requestMicrophone(owner, previous, requested) }
    }
}

@Composable
internal fun MicrophoneSettingsScreen(
    navigateBack: (() -> Unit)?,
    session: Long?,
    selectedMode: MicrophoneMode?,
    update: ControlUpdate?,
    request: (Long, MicrophoneMode?, MicrophoneMode?) -> Unit,
) {
    val current = update?.takeIf { it.session == session }
    val choice = (current?.request as? ControlRequest.Microphone)?.choice
    val read = ControlRequest.Microphone()
    StyledScaffold(
        title = stringResource(R.string.microphone),
        navigateBack = navigateBack
    ) { topPadding, bottomPadding ->
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)
        ) {
            Spacer(Modifier.height(topPadding + 8.dp))
            val colors = ListItemDefaults.segmentedColors().copy(
                containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                disabledContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh
            )
            // Keep the confirmed selection legible even while edits are disabled.
            val reportedColors = colors.copy(
                disabledContainerColor = MaterialTheme.colorScheme.primaryContainer,
                disabledContentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                disabledTrailingContentColor = MaterialTheme.colorScheme.onPrimaryContainer
            )
            StyledList {
                for (mode in MicrophoneMode.entries) {
                    val enabled = session != null && mode != selectedMode &&
                        current?.allows(ControlRequest.Microphone(mode)) != false
                    styledListItem(
                        contentText = stringResource(mode.label),
                        selected = mode == selectedMode,
                        enabled = enabled,
                        colors = if (mode == selectedMode) reportedColors else colors,
                        onClick = { if (enabled) request(session, selectedMode, mode) }
                    )
                }
            }
            val hint = when {
                session == null -> stringResource(R.string.not_connected)
                choice != null && current.status == ControlUpdateStatus.WAITING ->
                    stringResource(R.string.microphone_waiting, stringResource(choice.label))
                choice != null && current.status == ControlUpdateStatus.NO_REPLY && choice != selectedMode ->
                    stringResource(R.string.microphone_unconfirmed, stringResource(choice.label))
                choice != null && current.status == ControlUpdateStatus.NOT_SENT ->
                    stringResource(R.string.control_request_unsent)
                selectedMode == null -> stringResource(R.string.microphone_no_report)
                else -> stringResource(R.string.microphone_report_hint)
            }
            Text(
                hint, style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(vertical = 12.dp).semantics { liveRegion = LiveRegionMode.Polite }
            )
            if (session != null) {
                val status = current?.takeIf { it.request == read }?.status
                ControlUpdateAction(status, current?.allows(read) != false) { request(session, selectedMode, null) }
            }
            Spacer(Modifier.height(bottomPadding + 16.dp))
        }
    }
}
