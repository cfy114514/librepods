package me.kavishdevar.librepods.presentation.screens.apple

import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.flow.Flow
import me.kavishdevar.librepods.R
import me.kavishdevar.librepods.core.data.audio.MicrophoneState
import me.kavishdevar.librepods.core.data.recording.RecordingError
import me.kavishdevar.librepods.core.data.recording.RecordingState
import me.kavishdevar.librepods.core.devices.ConnectionState
import me.kavishdevar.librepods.presentation.components.primitives.StyledButton
import me.kavishdevar.librepods.presentation.components.primitives.StyledScaffold
import me.kavishdevar.librepods.presentation.viewmodel.AppleViewModel
import me.kavishdevar.librepods.presentation.viewmodel.RecordingExportViewModel
import me.kavishdevar.librepods.repository.SavedRecording

@Composable
fun RecordingScreenRoute(
    viewModel: AppleViewModel,
    navigateBack: (() -> Unit)?
) {
    val uiState by viewModel.uiState.collectAsState()
    val connection by viewModel.connection.collectAsState()
    val recordings by produceState<List<SavedRecording>?>(null, viewModel, uiState.state.recordingState) {
        if (uiState.state.recordingState.recording == null) value = viewModel.recordings()
    }

    val take = uiState.state.recordingState.recording
    RecordingScreen(
        status = uiState.state.recordingState,
        samples = remember(viewModel, take) { viewModel.recordingLevels(take) },
        navigateBack = navigateBack,
        recordings = recordings,
        connected = connection == ConnectionState.CONNECTED,
        startRecording = viewModel::startRecording,
        stopRecording = viewModel::stopRecording,
    )
}

@Composable
internal fun RecordingScreen(
    status: RecordingState,
    samples: Flow<MicrophoneState>,
    navigateBack: (() -> Unit)?,
    recordings: List<SavedRecording>?,
    connected: Boolean,
    startRecording: () -> Unit,
    stopRecording: () -> Unit,
) {
    val export: RecordingExportViewModel = viewModel()
    StyledScaffold(
        title = stringResource(R.string.recorder),
        navigateBack = navigateBack
    ) { topPadding, bottomPadding ->
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
        ) {
            Spacer(modifier = Modifier.height(topPadding))

            AnimatedContent(
                targetState = status.isRecording,
                label = "recording",
                modifier = Modifier.padding(vertical = 24.dp).weight(1f)
            ) { recording ->
                when {
                    recording -> RecordingMeterPanel(status.recording?.uuid?.toString().orEmpty(), samples)
                    recordings == null -> CircularProgressIndicator()
                    recordings.isNotEmpty() -> RecordingLibrary(recordings, export::choose)
                    !status.finishing -> Text(
                        stringResource(R.string.recorder_empty),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.bodyMedium
                    )
                }
            }

            status.error?.let { issue ->
                val message = when (issue) {
                    RecordingError.START -> R.string.recorder_start_failed
                    RecordingError.NO_AUDIO -> R.string.recorder_audio_failed
                    RecordingError.STORAGE -> R.string.recorder_storage_failed
                    RecordingError.OVERFLOW, RecordingError.DECODE -> R.string.recorder_decode_failed
                    RecordingError.STOP -> R.string.recorder_stop_failed
                }
                Text(
                    stringResource(message),
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.padding(bottom = 12.dp),
                    style = MaterialTheme.typography.bodyMedium
                )
            }
            StyledButton(
                modifier = Modifier.fillMaxWidth(),
                enabled = connected && !status.finishing,
                onClick = if (status.isRecording) stopRecording else startRecording
            ) {
                Text(
                    text = stringResource(when {
                        status.isRecording -> R.string.recorder_stop
                        status.finishing -> R.string.recorder_saving
                        else -> R.string.recorder_start
                    }),
                    style = MaterialTheme.typography.labelMedium
                )
            }
            Spacer(modifier = Modifier.height(bottomPadding))
        }
    }
}
