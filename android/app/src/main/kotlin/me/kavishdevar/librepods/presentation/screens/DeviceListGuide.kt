package me.kavishdevar.librepods.presentation.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import me.kavishdevar.librepods.R
import me.kavishdevar.librepods.presentation.components.primitives.MaterialButtonStyle
import me.kavishdevar.librepods.presentation.components.primitives.StyledButton
import me.kavishdevar.librepods.services.AudioCheckStatus

internal enum class DeviceListPrompt(val title: Int, val detail: Int? = null, val button: Int? = null) {
    LOADING(R.string.devices_loading),
    STORAGE(R.string.devices_load_failed, R.string.devices_load_detail, R.string.storage_retry),
    INCOMPLETE(R.string.devices_load_failed, R.string.devices_check_incomplete, R.string.storage_retry),
    UNSAVED(R.string.devices_save_failed, R.string.devices_save_detail, R.string.storage_retry),
    BLUETOOTH(R.string.devices_bluetooth_off, R.string.devices_bluetooth_detail, R.string.devices_settings),
    PAIR(R.string.devices_pair, R.string.devices_pair_detail, R.string.devices_settings)
}

@Composable
internal fun DeviceListGuide(
    prompt: DeviceListPrompt,
    showCompatibilityWarning: Boolean = false,
    audioCheck: AudioCheckStatus = AudioCheckStatus.IDLE,
    checkAudio: (() -> Unit)? = null,
    action: () -> Unit
) {
    val check = checkAudio?.takeIf { prompt == DeviceListPrompt.PAIR }
    val status = if (check != null) audioCheck else AudioCheckStatus.IDLE
    val detail = when (status) {
        AudioCheckStatus.IDLE -> prompt.detail
        AudioCheckStatus.CHECKING -> R.string.devices_checking
        AudioCheckStatus.NO_AUDIO -> R.string.devices_check_no_audio
        AudioCheckStatus.NO_SERVICE -> R.string.devices_check_no_service
        AudioCheckStatus.INCOMPLETE -> R.string.devices_check_incomplete
    }
    Column(
        modifier = Modifier.fillMaxWidth()
            .background(MaterialTheme.colorScheme.surfaceContainerLow, RoundedCornerShape(28.dp))
            .padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        if (prompt == DeviceListPrompt.LOADING || status == AudioCheckStatus.CHECKING) {
            CircularProgressIndicator(modifier = Modifier.size(if (check == null) 32.dp else 64.dp))
        } else {
            Icon(
                painterResource(R.drawable.ic_airpods),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(64.dp)
            )
        }
        val title = if (status == AudioCheckStatus.IDLE) prompt.title else R.string.bluetooth
        Text(stringResource(title), style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center)
        detail?.let {
            Text(
                stringResource(it),
                modifier = if (check != null) Modifier.semantics { liveRegion = LiveRegionMode.Polite } else Modifier,
                style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        if (prompt == DeviceListPrompt.PAIR && showCompatibilityWarning) {
            Text(
                stringResource(R.string.compatibility_check_bypassed),
                style = MaterialTheme.typography.bodyMedium,
                textAlign = TextAlign.Center,
                color = MaterialTheme.colorScheme.error
            )
        }
        prompt.button?.let { button ->
            StyledButton(onClick = action) { Text(stringResource(button), textAlign = TextAlign.Center) }
        }
        if (check != null) {
            StyledButton(
                onClick = check,
                enabled = status != AudioCheckStatus.CHECKING,
                materialButtonStyle = MaterialButtonStyle.Normal
            ) {
                Text(stringResource(R.string.devices_check), textAlign = TextAlign.Center)
            }
        }
    }
}
