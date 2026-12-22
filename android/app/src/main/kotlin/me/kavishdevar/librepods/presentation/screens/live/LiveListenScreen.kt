package me.kavishdevar.librepods.presentation.screens.live

import android.content.Context
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.core.content.edit
import me.kavishdevar.librepods.R
import me.kavishdevar.librepods.audio.CapturePhase
import me.kavishdevar.librepods.audio.LiveListenController
import me.kavishdevar.librepods.audio.LiveListenError
import me.kavishdevar.librepods.core.bluetooth.MacAddress
import me.kavishdevar.librepods.presentation.components.primitives.StyledList
import me.kavishdevar.librepods.presentation.components.primitives.StyledToggle
import me.kavishdevar.librepods.presentation.components.primitives.styledListItem
import me.kavishdevar.librepods.services.LiveListenService

private val gains = listOf(0.5f, 1f, 1.5f, 2f)

@Composable
internal fun LiveListenScreen(initialDevice: MacAddress?, devices: AudioDevices, navigateBack: (() -> Unit)?) {
    val context = LocalContext.current
    val preferences = remember(context) { context.getSharedPreferences("settings", Context.MODE_PRIVATE) }
    val state by LiveListenController.state.collectAsState()
    val idle = state.phase == CapturePhase.IDLE
    var selected by rememberSaveable(initialDevice?.value) { mutableStateOf(initialDevice?.value) }
    var gain by remember(preferences) {
        val saved = runCatching { preferences.getFloat("live_listen_gain", 1f) }.getOrNull()
        mutableFloatStateOf(gains.firstOrNull { it == saved } ?: 1f)
    }
    val microphone = rememberMicrophoneStart<String> { address ->
        if (idle && devices.hasTarget(address)) {
            LiveListenController.gain = gain
            LiveListenService.start(context, address)
        }
    }
    val title = stringResource(R.string.live_listen)
    LiveAudioPage(title, navigateBack) {
        Text(stringResource(R.string.live_listen_description), style = MaterialTheme.typography.bodyMedium)
        StyledToggle(
            label = title,
            description = stringResource(when (state.phase) {
                CapturePhase.STARTING -> R.string.live_listen_starting
                CapturePhase.LISTENING -> R.string.live_listen_notification
                CapturePhase.STOPPING -> R.string.live_listen_stopping
                CapturePhase.IDLE -> if (microphone.pending) R.string.live_audio_applying else R.string.live_listen_off
            }),
            checked = !idle && state.phase != CapturePhase.STOPPING,
            enabled = !microphone.pending && state.phase != CapturePhase.STOPPING && (!idle || devices.hasTarget(selected)),
            onCheckedChange = { enabled ->
                if (enabled) selected?.let(microphone.start) else LiveListenService.stop(context)
            }
        )
        val error = if (microphone.denied) LiveListenError.PERMISSION else state.error
        if (error != null) CaptureError(when (error) {
            LiveListenError.PERMISSION -> R.string.live_listen_permission
            LiveListenError.NO_HEADPHONES -> R.string.live_listen_no_headphones
            LiveListenError.NO_MICROPHONE -> R.string.live_listen_no_microphone
            LiveListenError.MICROPHONE_BUSY -> R.string.translation_microphone_busy
            LiveListenError.FOCUS_LOST -> R.string.live_listen_focus_lost
            LiveListenError.ROUTE_CHANGED -> R.string.live_listen_route_changed
            else -> R.string.live_listen_audio_error
        }, error == LiveListenError.PERMISSION)
        HeadphonePicker(devices, if (idle) selected else state.address, idle && !microphone.pending) { selected = it }
        StyledList(
            title = stringResource(R.string.live_listen_gain),
            description = stringResource(R.string.live_listen_latency)
        ) {
            for (value in gains) styledListItem(
                contentText = "${value}×",
                selected = gain == value,
                onClick = {
                    gain = value
                    LiveListenController.gain = value
                    preferences.edit { putFloat("live_listen_gain", value) }
                }
            )
        }
    }
}
