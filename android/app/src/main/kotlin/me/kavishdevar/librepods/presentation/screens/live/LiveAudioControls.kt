package me.kavishdevar.librepods.presentation.screens.live

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import me.kavishdevar.librepods.R
import me.kavishdevar.librepods.audio.CapturePhase
import me.kavishdevar.librepods.audio.LiveListenController
import me.kavishdevar.librepods.core.bluetooth.MacAddress
import me.kavishdevar.librepods.core.devices.AppleDevice
import me.kavishdevar.librepods.core.devices.Device
import me.kavishdevar.librepods.presentation.components.primitives.StyledList
import me.kavishdevar.librepods.presentation.components.primitives.StyledListItem
import me.kavishdevar.librepods.presentation.components.primitives.StyledScaffold
import me.kavishdevar.librepods.presentation.components.primitives.styledListItem
import me.kavishdevar.librepods.translation.LiveTranslationController

@Composable
internal fun LiveAudioLinks(listen: () -> Unit, translate: () -> Unit) {
    val relay by LiveListenController.state.collectAsState()
    val translation by LiveTranslationController.state.collectAsState()
    StyledList(title = stringResource(R.string.live_audio_title)) {
        styledListItem(
            contentText = stringResource(R.string.live_listen),
            supportingText = if (relay.phase == CapturePhase.LISTENING)
                stringResource(R.string.live_listen_notification) else null,
            onClick = listen
        )
        styledListItem(
            contentText = stringResource(R.string.live_translation),
            supportingText = if (translation.phase == CapturePhase.LISTENING)
                stringResource(R.string.translation_listening) else null,
            onClick = translate
        )
    }
}

@Composable
internal fun LiveAudioPage(title: String, navigateBack: (() -> Unit)?, content: @Composable ColumnScope.() -> Unit) {
    StyledScaffold(title = title, navigateBack = navigateBack) { top, bottom ->
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Spacer(Modifier.height(top))
            content()
            Spacer(Modifier.height(bottom))
        }
    }
}

internal typealias AudioDevices = Map<MacAddress, Device<*, *, *>>

@Composable
internal fun HeadphonePicker(
    devices: AudioDevices,
    selected: String?,
    enabled: Boolean,
    onSelect: (String) -> Unit
) {
    val options = devices.filterValues { it is AppleDevice }
    if (options.isNotEmpty()) {
        StyledList(title = stringResource(R.string.live_audio_target)) {
            options.forEach { (mac, device) ->
                val metadata by device.metadata.collectAsState()
                styledListItem(
                    contentText = metadata.name,
                    supportingText = mac.toRedactedString(),
                    selected = mac.value == selected,
                    enabled = enabled,
                    onClick = { onSelect(mac.value) }
                )
            }
        }
    }
    if (options.isEmpty() || (selected != null && options.keys.none { it.value == selected })) {
        Text(stringResource(R.string.live_listen_no_headphones), style = MaterialTheme.typography.bodyMedium)
    }
}

internal fun AudioDevices.hasTarget(address: String?): Boolean =
    entries.any { it.key.value == address && it.value is AppleDevice }

internal class MicrophoneStart<T>(val pending: Boolean, val denied: Boolean, val start: (T) -> Unit)

/** The pending action belongs only to this screen. A restored permission grant cannot start a mic. */
@Composable
internal fun <T : Any> rememberMicrophoneStart(onStart: (T) -> Unit): MicrophoneStart<T> {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var pending by remember { mutableStateOf<T?>(null) }
    var denied by remember { mutableStateOf(false) }
    val permission = Manifest.permission.RECORD_AUDIO
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        val request = pending
        pending = null
        denied = !granted
        if (granted && request != null && lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) onStart(request)
    }
    return MicrophoneStart(pending != null, denied) { request ->
        if (pending == null && lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
            denied = false
            if (context.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED) onStart(request)
            else {
                pending = request
                try {
                    launcher.launch(permission)
                } catch (_: RuntimeException) {
                    pending = null
                    denied = true
                }
            }
        }
    }
}

@Composable
internal fun CaptureError(message: Int, permissions: Boolean) {
    val context = LocalContext.current
    Text(stringResource(message), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
    if (permissions) {
        StyledListItem(contentText = stringResource(R.string.live_listen_open_permissions), onClick = {
            try {
                context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, "package:${context.packageName}".toUri()))
            } catch (_: RuntimeException) {
                Toast.makeText(context, R.string.translation_settings_unavailable, Toast.LENGTH_SHORT).show()
            }
        })
    }
}
