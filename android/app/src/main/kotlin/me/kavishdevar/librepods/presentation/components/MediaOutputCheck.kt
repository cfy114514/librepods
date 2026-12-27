package me.kavishdevar.librepods.presentation.components

import android.os.SystemClock
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import me.kavishdevar.librepods.R
import me.kavishdevar.librepods.presentation.icons.LocalIcons
import me.kavishdevar.librepods.utils.MediaDestination
import me.kavishdevar.librepods.utils.MediaOutputReading

private const val OUTPUT_FRESH_MS = 15_000L

private class OutputRequest(val started: Long) {
    var result by mutableStateOf<MediaOutputReading?>(null)
}

/** A tap reads the route once. Never turn the periodic health refresh into an audio poll. */
@Composable
internal fun MediaOutputCheck(peer: String, read: suspend (String) -> MediaOutputReading) {
    val owner = LocalLifecycleOwner.current
    fun resumed() = owner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)
    var request by remember(owner, peer) { mutableStateOf<OutputRequest?>(null) }
    LifecycleEventEffect(Lifecycle.Event.ON_PAUSE) { request = null }

    val current = request
    LaunchedEffect(current) {
        if (current == null) return@LaunchedEffect
        // The platform read may block. Expire its UI independently so the user can retry.
        launch {
            val elapsed = SystemClock.elapsedRealtime() - current.started
            delay((OUTPUT_FRESH_MS - elapsed).coerceIn(0L, OUTPUT_FRESH_MS))
            if (request === current) request = null
        }
        val reading = try {
            read(peer)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: RuntimeException) {
            MediaOutputReading()
        }
        if (request !== current) return@LaunchedEffect
        val age = SystemClock.elapsedRealtime() - current.started
        if (resumed() && age in 0L until OUTPUT_FRESH_MS) {
            current.result = reading
        } else {
            request = null
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        val checking = current != null && current.result == null
        OutlinedButton(
            enabled = !checking,
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
            onClick = {
                if (resumed() && (request == null || request?.result != null)) {
                    request = OutputRequest(SystemClock.elapsedRealtime())
                }
            }
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(LocalIcons.current.SpeakerMin, contentDescription = null, modifier = Modifier.size(18.dp))
                Text(
                    stringResource(if (checking) R.string.connection_health_refreshing else R.string.media_output_check),
                    style = MaterialTheme.typography.labelLarge.copy(lineBreak = LineBreak.Heading)
                )
            }
        }
        current?.result?.let { MediaOutputResult(it) }
    }
}

@Composable
private fun MediaOutputResult(reading: MediaOutputReading) {
    Surface(
        modifier = Modifier.fillMaxWidth().semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainer
    ) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                stringResource(when (reading.destination) {
                    MediaDestination.THIS_PAIR -> R.string.media_output_pair
                    MediaDestination.PHONE -> R.string.media_output_phone
                    MediaDestination.OTHER -> R.string.media_output_other
                    MediaDestination.UNKNOWN -> R.string.media_output_unknown
                }),
                style = MaterialTheme.typography.bodyMedium
            )
            if (reading.silenced) {
                Text(
                    stringResource(R.string.media_output_silent),
                    style = MaterialTheme.typography.bodyMediumEmphasized
                )
            }
        }
    }
}
