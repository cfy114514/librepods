package me.kavishdevar.librepods.presentation.screens.apple

import android.content.Context
import android.content.Intent
import android.text.format.DateFormat
import android.text.format.Formatter
import android.widget.Toast
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLocale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import java.io.File
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import me.kavishdevar.librepods.BuildConfig
import me.kavishdevar.librepods.R
import me.kavishdevar.librepods.presentation.components.primitives.StyledListItemContent
import me.kavishdevar.librepods.presentation.components.primitives.StyledListItemOrientation
import me.kavishdevar.librepods.presentation.icons.LocalIcons
import me.kavishdevar.librepods.repository.SavedRecording

@Composable
internal fun RecordingLibrary(recordings: List<SavedRecording>) {
    val locale = LocalLocale.current.platformLocale
    val context = LocalContext.current
    val zone = ZoneId.systemDefault()
    val use24 = DateFormat.is24HourFormat(context)
    val formatter = remember(locale, zone, use24) {
        val date = DateFormat.getBestDateTimePattern(locale, "yMMMd")
        val time = DateFormat.getBestDateTimePattern(locale, if (use24) "Hms" else "hms")
        DateTimeFormatter.ofPattern("$date · $time", locale).withZone(zone)
    }
    LazyColumn(Modifier.fillMaxWidth()) {
        item(key = "title", contentType = "title") {
            Text(
                text = stringResource(R.string.recordings),
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp).semantics { heading() },
                style = MaterialTheme.typography.labelMediumEmphasized,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        itemsIndexed(recordings, key = { _, take -> take.file.name }) { index, take ->
            val date = remember(take, formatter) {
                formatter.format(Instant.ofEpochMilli(take.createdAt.toEpochMilliseconds()))
            }
            val size = remember(take, context, locale) { Formatter.formatShortFileSize(context, take.sizeBytes) }
            val millis by produceState<Long?>(null, take) { value = take.durationMs() }
            val details = remember(locale, size, millis) {
                val seconds = millis?.div(1000)
                if (seconds == null) "WAV · $size"
                else "%02d:%02d · %s".format(locale, seconds / 60, seconds % 60, size)
            }
            StyledListItemContent(
                modifier = Modifier.fillMaxWidth(),
                index = index,
                count = recordings.size,
                enabled = true,
                orientation = StyledListItemOrientation.Vertical,
                content = { Text(date, style = MaterialTheme.typography.bodyMediumEmphasized) },
                supportingContent = {
                    Text(
                        details,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.bodySmall
                    )
                },
                leadingContent = {
                    Icon(
                        LocalIcons.current.Play,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(start = 8.dp, end = 4.dp).size(20.dp)
                    )
                },
                onClick = { openRecording(context, take.file) }
            )
        }
    }
}

private fun openRecording(context: Context, file: File) {
    try {
        val uri = FileProvider.getUriForFile(context, "${BuildConfig.APPLICATION_ID}.provider", file)
        val open = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "audio/wav")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(open, null))
    } catch (_: RuntimeException) {
        Toast.makeText(context, R.string.recorder_open_failed, Toast.LENGTH_LONG).show()
    }
}
