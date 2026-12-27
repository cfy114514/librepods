package me.kavishdevar.librepods.presentation.screens.apple

import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import me.kavishdevar.librepods.R
import me.kavishdevar.librepods.audio.RecordingCopyMode
import me.kavishdevar.librepods.presentation.components.primitives.StyledButton
import me.kavishdevar.librepods.presentation.components.primitives.StyledConfirmationDialog
import me.kavishdevar.librepods.presentation.components.primitives.StyledDialogFrame
import me.kavishdevar.librepods.presentation.viewmodel.RecordingExport
import me.kavishdevar.librepods.presentation.viewmodel.RecordingExportViewModel

/** Register the launcher above the lazy rows, even while the library reloads. */
@Composable
internal fun RecordingExportDialog(model: RecordingExportViewModel = viewModel()) {
    val app = LocalContext.current.applicationContext
    val state by model.state.collectAsStateWithLifecycle()
    if (state == RecordingExport.Idle) return
    val contract = remember {
        object : ActivityResultContracts.CreateDocument("audio/wav") {
            override fun createIntent(context: Context, input: String): Intent =
                super.createIntent(context, input).addCategory(Intent.CATEGORY_OPENABLE)
        }
    }
    val picker = rememberLauncherForActivityResult(contract) { uri ->
        model.destination(app.contentResolver, uri)
    }
    when (val current = state) {
        RecordingExport.Idle, is RecordingExport.Picking -> Unit
        is RecordingExport.Options -> {
            val format = rememberRecordingDateFormat()
            StyledConfirmationDialog(
                visible = true,
                title = stringResource(R.string.recorder_copy_title),
                message = remember(current.take, format) { current.take.displayDate(format) },
                confirmText = stringResource(R.string.recorder_copy_pick),
                dismissText = stringResource(R.string.cancel),
                onConfirm = { model.pick { picker.launch(it) } },
                onDismiss = model::dismiss,
                details = { CopyOptions(current, model::select) }
            )
        }
        is RecordingExport.Saving -> {
            val percent by current.percent.collectAsStateWithLifecycle()
            StyledDialogFrame(stringResource(R.string.recorder_copy_busy), model::dismiss) {
                LinearProgressIndicator(
                    progress = { percent / 100f },
                    modifier = Modifier.fillMaxWidth()
                )
                StyledButton(onClick = model::dismiss, modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.cancel))
                }
            }
        }
        RecordingExport.Result.SAVED, RecordingExport.Result.NO_PICKER -> {
            LaunchedEffect(current) {
                val message = if (current == RecordingExport.Result.SAVED) R.string.recorder_copy_saved
                    else R.string.recorder_copy_no_picker
                Toast.makeText(app, message, Toast.LENGTH_LONG).show()
                model.dismiss()
            }
        }
        RecordingExport.Result.FAILED, RecordingExport.Result.CANCELLED -> {
            val title = if (current == RecordingExport.Result.FAILED) R.string.recorder_copy_failed
                else R.string.recorder_copy_cancelled
            StyledDialogFrame(stringResource(title), model::dismiss) {
                Text(stringResource(R.string.recorder_copy_partial), style = MaterialTheme.typography.bodyMedium)
                StyledButton(onClick = model::dismiss, modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(android.R.string.ok))
                }
            }
        }
    }
}

@Composable
private fun CopyOptions(options: RecordingExport.Options, select: (RecordingCopyMode) -> Unit) {
    val colors = MaterialTheme.colorScheme
    val type = MaterialTheme.typography
    Column(Modifier.fillMaxWidth().selectableGroup(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        for (mode in RecordingCopyMode.entries) {
            if (!options.supports(mode)) continue
            val selected = options.mode == mode
            val label = when (mode) {
                RecordingCopyMode.ORIGINAL -> R.string.recorder_copy_original
                RecordingCopyMode.LOW_CUT -> R.string.recorder_copy_low_cut
                RecordingCopyMode.DENOISE -> R.string.recorder_copy_denoise
            }
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = if (selected) colors.primaryContainer else colors.surfaceContainerLowest,
                contentColor = if (selected) colors.onPrimaryContainer else colors.onSurface
            ) {
                Row(
                    Modifier.fillMaxWidth()
                        .selectable(selected, role = Role.RadioButton) { select(mode) }
                        .heightIn(min = 52.dp)
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    RadioButton(selected, onClick = null)
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(stringResource(label), style = type.bodyMediumEmphasized)
                        if (mode == RecordingCopyMode.DENOISE) {
                            Text(stringResource(R.string.recorder_copy_denoise_hint), style = type.bodySmall)
                        }
                    }
                }
            }
        }
    }
    Text(
        text = stringResource(R.string.recorder_copy_note),
        style = type.bodySmall,
        color = colors.onSurfaceVariant,
        textAlign = TextAlign.Start
    )
}
