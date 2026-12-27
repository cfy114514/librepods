package me.kavishdevar.librepods.presentation.screens.apple

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import me.kavishdevar.librepods.R
import me.kavishdevar.librepods.presentation.components.primitives.StyledScaffold
import me.kavishdevar.librepods.presentation.viewmodel.RecordingExportViewModel
import me.kavishdevar.librepods.repository.RecordingRepository
import me.kavishdevar.librepods.repository.SavedRecording

/** The files belong to the app. Browsing them requires no device or capture session. */
@Composable
internal fun SavedRecordingsScreen(
    repository: RecordingRepository,
    navigateBack: (() -> Unit)?,
) {
    val export: RecordingExportViewModel = viewModel()
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val recordings by produceState<List<SavedRecording>?>(null, repository, lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            value = withContext(Dispatchers.IO) { repository.recordings() }
        }
    }
    StyledScaffold(
        title = stringResource(R.string.recordings_saved),
        navigateBack = navigateBack
    ) { top, bottom ->
        Box(
            modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp)
                .padding(top = top + 8.dp, bottom = bottom + 8.dp),
            contentAlignment = Alignment.TopCenter
        ) {
            val files = recordings
            when {
                files == null -> CircularProgressIndicator(Modifier.align(Alignment.Center))
                files.isEmpty() -> Text(
                    stringResource(R.string.recorder_empty),
                    modifier = Modifier.align(Alignment.Center),
                    textAlign = TextAlign.Center,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodyMedium
                )
                else -> RecordingLibrary(files, export::choose, standalone = true)
            }
        }
    }
}
