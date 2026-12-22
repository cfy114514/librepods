package me.kavishdevar.librepods.presentation.screens.live

import android.content.Context
import android.view.translation.TranslationCapability
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.compose.ui.platform.LocalLocale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withTimeoutOrNull
import me.kavishdevar.librepods.R
import me.kavishdevar.librepods.audio.CapturePhase
import me.kavishdevar.librepods.core.bluetooth.MacAddress
import me.kavishdevar.librepods.presentation.components.primitives.StyledList
import me.kavishdevar.librepods.presentation.components.primitives.StyledListItem
import me.kavishdevar.librepods.presentation.components.primitives.StyledToggle
import me.kavishdevar.librepods.presentation.components.primitives.styledListItem
import me.kavishdevar.librepods.services.LiveTranslationService
import me.kavishdevar.librepods.translation.LiveTranslationController
import me.kavishdevar.librepods.translation.PlatformTranslationCapabilities
import me.kavishdevar.librepods.translation.TranslationError
import me.kavishdevar.librepods.translation.TranslationOutput
import me.kavishdevar.librepods.translation.TranslationPair
import me.kavishdevar.librepods.translation.TranslationState
import me.kavishdevar.librepods.translation.pair

private suspend fun installedPairs(context: Context) =
    PlatformTranslationCapabilities.load(context, refresh = true)
        .filter { it.state == TranslationCapability.STATE_ON_DEVICE }.map { it.pair() }

private data class TranslationRequest(val pair: TranslationPair, val mode: TranslationOutput, val address: String?)

@Composable
internal fun LiveTranslationScreen(
    initialDevice: MacAddress?,
    devices: AudioDevices,
    navigateBack: (() -> Unit)?,
    discover: suspend (Context) -> List<TranslationPair> = ::installedPairs
) {
    val context = LocalContext.current
    val activity = LocalActivity.current
    val state by LiveTranslationController.state.collectAsState()
    val idle = state.phase == CapturePhase.IDLE
    val locale = LocalLocale.current.platformLocale
    var languages by remember(locale) { mutableStateOf(TranslationLanguages(emptyList(), locale)) }
    var loading by remember { mutableStateOf(true) }
    var refresh by remember { mutableIntStateOf(0) }
    var source by rememberSaveable { mutableStateOf(state.pair?.source) }
    var target by rememberSaveable { mutableStateOf(state.pair?.target) }
    var selected by rememberSaveable(initialDevice?.value) { mutableStateOf(initialDevice?.value) }
    // Speaker is never the default, even when the last session used it.
    var output by remember(initialDevice) {
        mutableStateOf(if (initialDevice == null) TranslationOutput.CAPTIONS else TranslationOutput.AIRPODS)
    }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { refresh++ }
    LaunchedEffect(context, locale, refresh, idle) {
        if (!idle) return@LaunchedEffect
        loading = true
        val installed = try {
            withTimeoutOrNull(10_000) { discover(context) }.orEmpty()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            emptyList()
        }
        languages = TranslationLanguages(installed, locale)
        loading = false
    }
    DisposableEffect(activity) {
        onDispose {
            if (activity?.isChangingConfigurations != true) LiveTranslationController.sessions.clearTranscript()
        }
    }
    val pair = if (idle) languages.choose(source, target) else state.pair
    val mode = if (idle) output else state.output
    val microphone = rememberMicrophoneStart<TranslationRequest> { request ->
        if (idle && request.pair in languages.pairs &&
            (request.mode != TranslationOutput.AIRPODS || devices.hasTarget(request.address))) {
            LiveTranslationService.start(context, request.pair, request.mode, request.address)
            if (request.mode == TranslationOutput.SPEAKER) output = TranslationOutput.CAPTIONS
        }
    }
    val editable = idle && !microphone.pending
    val ready = !loading && pair != null && (mode != TranslationOutput.AIRPODS || devices.hasTarget(selected))
    val title = stringResource(R.string.live_translation)
    LiveAudioPage(title, navigateBack) {
        if (idle) Text(stringResource(R.string.translation_description), style = MaterialTheme.typography.bodyMedium)
        StyledToggle(
            label = title,
            description = stringResource(when (state.phase) {
                CapturePhase.STARTING -> R.string.translation_starting
                CapturePhase.LISTENING -> R.string.translation_listening
                CapturePhase.STOPPING -> R.string.live_listen_stopping
                CapturePhase.IDLE -> when {
                    microphone.pending -> R.string.live_audio_applying
                    loading -> R.string.translation_checking
                    else -> R.string.live_listen_off
                }
            }),
            checked = !idle && state.phase != CapturePhase.STOPPING,
            enabled = !microphone.pending && state.phase != CapturePhase.STOPPING && (!idle || ready),
            onCheckedChange = { enabled ->
                if (!enabled) LiveTranslationService.stop(context)
                else if (pair != null && ready) microphone.start(TranslationRequest(pair, mode, selected))
            }
        )
        val error = if (microphone.denied) TranslationError.PERMISSION else state.error
        if (error != null) CaptureError(translationErrorResource(error), error == TranslationError.PERMISSION)
        if (!idle && mode == TranslationOutput.AIRPODS) {
            HeadphonePicker(devices, state.address, false) {}
        }
        if (!idle && pair != null) StyledList {
            styledListItem(
                contentText = "${languageName(pair.source)} → ${languageName(pair.target)}",
                supportingText = stringResource(mode.label()),
                onClick = null
            )
        }
        TranslationCaptions(state)
        if (idle && !loading && pair == null) {
            Text(stringResource(R.string.translation_no_translator), color = MaterialTheme.colorScheme.error)
        }
        if (idle && pair != null) {
            TranslationLanguagesPicker(languages, pair, editable && !loading) {
                source = it.source
                target = it.target
            }
            StyledList(title = stringResource(R.string.live_audio_output)) {
                TranslationOutput.entries.forEach { option ->
                    styledListItem(
                        contentText = stringResource(option.label()),
                        selected = mode == option,
                        enabled = editable,
                        onClick = { output = option }
                    )
                }
            }
            if (mode == TranslationOutput.AIRPODS) {
                HeadphonePicker(devices, selected, editable) { selected = it }
            } else if (mode == TranslationOutput.SPEAKER) {
                Text(stringResource(R.string.translation_speaker_warning), color = MaterialTheme.colorScheme.error)
            }
        }
        if (idle) {
            TranslationServices(loading) { refresh++ }
            Text(stringResource(R.string.translation_limitations), style = MaterialTheme.typography.bodySmall)
        }
    }
}

private fun TranslationOutput.label() = when (this) {
    TranslationOutput.AIRPODS -> R.string.translation_output_airpods
    TranslationOutput.CAPTIONS -> R.string.translation_output_captions
    TranslationOutput.SPEAKER -> R.string.translation_output_speaker
}

@Composable
private fun TranslationCaptions(state: TranslationState) {
    if (state.partial.isNotBlank() || state.lines.isNotEmpty()) {
        Text(stringResource(R.string.translation_captions), style = MaterialTheme.typography.titleMedium)
        if (state.phase == CapturePhase.IDLE) {
            StyledListItem(
                contentText = stringResource(R.string.translation_clear),
                onClick = LiveTranslationController.sessions::clearTranscript
            )
        }
        if (state.partial.isNotBlank()) Text(state.partial, color = MaterialTheme.colorScheme.onSurfaceVariant)
        state.lines.asReversed().forEachIndexed { index, line ->
            Surface(
                modifier = Modifier.fillMaxWidth(),
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                shape = RoundedCornerShape(24.dp)
            ) {
                Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(line.original, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (line.translated.isNotBlank()) Text(
                        text = line.translated,
                        style = if (index == 0) MaterialTheme.typography.headlineMedium else MaterialTheme.typography.titleLarge,
                        modifier = if (index == 0) Modifier.semantics { liveRegion = LiveRegionMode.Polite } else Modifier
                    )
                }
            }
        }
    }
    if (state.skipped > 0) Text(stringResource(R.string.translation_skipped), color = MaterialTheme.colorScheme.error)
}

private fun translationErrorResource(error: TranslationError): Int = when (error) {
    TranslationError.PERMISSION -> R.string.live_audio_permission
    TranslationError.MICROPHONE_BUSY -> R.string.translation_microphone_busy
    TranslationError.NO_RECOGNIZER -> R.string.translation_no_recognizer
    TranslationError.NO_TRANSLATOR -> R.string.translation_no_translator
    TranslationError.LANGUAGE_MODEL -> R.string.translation_language_model
    TranslationError.NO_VOICE -> R.string.translation_no_voice
    TranslationError.NO_HEADPHONES -> R.string.live_listen_no_headphones
    TranslationError.ROUTE_CHANGED -> R.string.live_listen_route_changed
    TranslationError.TIMEOUT -> R.string.translation_timeout
    TranslationError.SERVICE, TranslationError.AUDIO, TranslationError.TRANSLATION -> R.string.translation_error
}
