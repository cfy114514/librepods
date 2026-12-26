/*
    LibrePods - AirPods liberated from Apple’s ecosystem
    Copyright (C) 2025 LibrePods contributors

    This program is free software: you can redistribute it and/or modify
    it under the terms of the GNU General Public License as published by
    the Free Software Foundation, either version 3 of the License, or
    any later version.

    This program is distributed in the hope that it will be useful,
    but WITHOUT ANY WARRANTY; without even the implied warranty of
    MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
    GNU General Public License for more details.

    You should have received a copy of the GNU General Public License
    along with this program.  If not, see <https://www.gnu.org/licenses/>.
*/

package me.kavishdevar.librepods.presentation.screens.apple

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import me.kavishdevar.librepods.R
import me.kavishdevar.librepods.presentation.navigation.ProtectEdits
import me.kavishdevar.librepods.core.bluetooth.aacp.types.ControlCommandIdentifier
import me.kavishdevar.librepods.core.bluetooth.att.ATTHandle
import me.kavishdevar.librepods.core.bluetooth.att.AttReading
import me.kavishdevar.librepods.core.bluetooth.att.AttStatus
import me.kavishdevar.librepods.core.devices.ConnectionState
import me.kavishdevar.librepods.data.HearingSettings
import me.kavishdevar.librepods.data.decodeHearingSettings
import me.kavishdevar.librepods.data.encodeHearingSettings
import me.kavishdevar.librepods.data.withLevels
import me.kavishdevar.librepods.presentation.components.primitives.StyledButton
import me.kavishdevar.librepods.presentation.components.primitives.StyledConfirmationDialog
import me.kavishdevar.librepods.presentation.components.primitives.StyledScaffold
import me.kavishdevar.librepods.presentation.components.primitives.StyledSlider
import me.kavishdevar.librepods.presentation.components.primitives.StyledToggle
import me.kavishdevar.librepods.presentation.icons.LocalIcons
import me.kavishdevar.librepods.presentation.viewmodel.AppleViewModel

@Composable
internal fun CharacteristicStatus(handle: ATTHandle, reading: AttReading?, read: () -> Unit) {
    if (reading?.status == AttStatus.READY) return
    val status = when (reading?.status) {
        AttStatus.READING -> R.string.att_reading
        AttStatus.SAVING -> R.string.att_saving
        AttStatus.UNAVAILABLE -> R.string.att_unavailable
        AttStatus.CHANGED -> R.string.att_changed
        AttStatus.UNVERIFIED -> R.string.att_unverified
        else -> null
    }
    if (status != null) Text(
        text = stringResource(status),
        style = MaterialTheme.typography.bodyMedium,
        modifier = Modifier.padding(12.dp)
    )
    if (reading?.busy != true) {
        StyledButton(modifier = Modifier.fillMaxWidth(), onClick = read) {
            Text(stringResource(if (handle == ATTHandle.LOUD_SOUND_REDUCTION) R.string.att_read_reduction else R.string.att_read))
        }
    }
}

@Composable
fun HearingAidAdjustmentsScreen(viewModel: AppleViewModel, navigateBack: (() -> Unit)?) {
    HearingEditor(viewModel, navigateBack, ATTHandle.HEARING_AID, R.string.adjustments)
}

@Composable
internal fun HearingEditor(
    viewModel: AppleViewModel,
    navigateBack: (() -> Unit)?,
    handle: ATTHandle,
    title: Int,
    hearingTest: Boolean = false
) {
    val ui by viewModel.uiState.collectAsState()
    val connection by viewModel.connection.collectAsState()
    val reading = ui.state.characteristics[handle]
    val custom = handle == ATTHandle.TRANSPARENCY
    val allowed = ui.vendorIdHook && handle.supportedBy(ui.metadata.model) && (!custom || ui.isPremium)
    val connected = connection == ConnectionState.CONNECTED

    LaunchedEffect(handle, allowed, connected) {
        if (allowed && connected && reading == null) viewModel.readCharacteristic(handle)
    }
    StyledScaffold(title = stringResource(title), navigateBack = navigateBack) { top, bottom ->
        Column(
            modifier = Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Spacer(Modifier.height(top))
            if (!allowed || !connected) {
                Text(stringResource(if (!connected) R.string.not_connected else R.string.att_unsupported))
            } else {
                CharacteristicStatus(handle, reading) { viewModel.readCharacteristic(handle) }
                val bytes = remember(reading) { reading?.bytes() }
                val profile = remember(reading) { bytes?.let { decodeHearingSettings(handle, it) } }
                if (reading?.status == AttStatus.READY && profile != null && bytes != null) {
                    var draft by remember(reading) { mutableStateOf(profile) }
                    ProtectEdits(!hearingTest && draft != profile)
                    val confirm = remember(reading) { mutableStateOf(false) }
                    val save = {
                        encodeHearingSettings(handle, bytes, draft)?.let { data ->
                            viewModel.saveCharacteristic(handle, reading, data)
                        }
                        Unit
                    }
                    if (hearingTest) {
                        HearingTestFields(profile, reading) { draft = it }
                    } else {
                        HearingSliders(draft, custom) { draft = it }
                        if (custom) TransparencyBands(draft) { draft = it }
                        else {
                            val key = ControlCommandIdentifier.HPS_GAIN_SWIPE
                            StyledToggle(
                                label = stringResource(R.string.swipe_to_control_amplification),
                                checked = ui.state.controlStates[key]?.firstOrNull()?.toInt() == 1,
                                onCheckedChange = { viewModel.setControlCommand(key, it) },
                                description = stringResource(R.string.swipe_amplification_description)
                            )
                        }
                    }
                    StyledButton(
                        modifier = Modifier.fillMaxWidth(),
                        enabled = draft != profile,
                        onClick = { if (hearingTest) confirm.value = true else save() }
                    ) { Text(stringResource(R.string.att_apply)) }
                    if (!hearingTest && draft != profile) {
                        StyledButton(modifier = Modifier.fillMaxWidth(), onClick = { draft = profile }) {
                            Text(stringResource(R.string.att_undo))
                        }
                    }
                    if (hearingTest) StyledConfirmationDialog(
                        showDialog = confirm,
                        title = stringResource(R.string.att_save_title),
                        message = stringResource(R.string.att_save_message),
                        confirmText = stringResource(R.string.att_apply),
                        dismissText = stringResource(R.string.cancel),
                        onConfirm = { confirm.value = false; save() },
                        backdrop = rememberLayerBackdrop()
                    )
                }
            }
            Spacer(Modifier.height(bottom))
        }
    }
}

@Composable
private fun HearingSliders(draft: HearingSettings, custom: Boolean, edit: (HearingSettings) -> Unit) {
    if (custom) StyledToggle(
        label = stringResource(R.string.transparency_mode),
        description = stringResource(R.string.customize_transparency_mode_description),
        checked = draft.enabled,
        onCheckedChange = { edit(draft.copy(enabled = it)) }
    )
    StyledSlider(
        label = stringResource(R.string.amplification), independent = true, valueRange = -1f..1f,
        value = draft.netAmplification, onValueChange = { edit(draft.withLevels(gain = it)) },
        startImageVector = LocalIcons.current.SpeakerMin, endImageVector = LocalIcons.current.SpeakerMax
    )
    StyledSlider(
        label = stringResource(R.string.balance), independent = true, valueRange = -1f..1f,
        value = draft.balance, onValueChange = { edit(draft.withLevels(pan = it)) },
        snapPoints = listOf(-1f, 0f, 1f),
        startLabel = stringResource(R.string.left), endLabel = stringResource(R.string.right)
    )
    StyledSlider(
        label = stringResource(R.string.tone), independent = true, valueRange = -1f..1f,
        value = draft.left.tone, onValueChange = {
            edit(draft.copy(left = draft.left.copy(tone = it), right = draft.right.copy(tone = it)))
        },
        startLabel = stringResource(R.string.darker), endLabel = stringResource(R.string.brighter)
    )
    StyledSlider(
        label = stringResource(R.string.ambient_noise_reduction), independent = true, valueRange = 0f..1f,
        value = draft.left.noiseReduction, onValueChange = {
            edit(draft.copy(left = draft.left.copy(noiseReduction = it), right = draft.right.copy(noiseReduction = it)))
        },
        startLabel = stringResource(R.string.less), endLabel = stringResource(R.string.more)
    )
    StyledToggle(
        label = stringResource(R.string.conversation_boost),
        description = stringResource(R.string.conversation_boost_description),
        checked = draft.left.conversationBoost,
        onCheckedChange = {
            edit(draft.copy(left = draft.left.copy(conversationBoost = it), right = draft.right.copy(conversationBoost = it)))
        }
    )
}
