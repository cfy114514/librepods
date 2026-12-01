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

package me.kavishdevar.librepods.presentation.screens

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import me.kavishdevar.librepods.R
import me.kavishdevar.librepods.bluetooth.AACPManager.Companion.ControlCommandIdentifiers
import me.kavishdevar.librepods.bluetooth.ATTHandles
import me.kavishdevar.librepods.presentation.components.StyledToggle
import me.kavishdevar.librepods.presentation.viewmodel.AirPodsUiState
import me.kavishdevar.librepods.presentation.viewmodel.AirPodsViewModel

@Composable
fun HearingProtectionScreen(viewModel: AirPodsViewModel, navigateToPurchase: () -> Unit) {
    val backdrop = rememberLayerBackdrop()
    val state by viewModel.uiState.collectAsState()

    SettingsColumn(modifier = Modifier.settingsSurface().layerBackdrop(backdrop)) {
        PremiumPrompt(!state.isPremium, navigateToPurchase)

        if (state.vendorIdHook) {
            LoudSoundReductionToggle(viewModel, state, title = R.string.environmental_noise)
            Spacer(modifier = Modifier.height(12.dp))
        }
        DeviceControlToggle(viewModel, state, ControlCommandIdentifiers.PPE_TOGGLE_CONFIG,
            R.string.ppe, R.string.workspace_use_description, title = R.string.workspace_use)
    }
}

internal fun AirPodsViewModel.setLoudSoundReduction(enabled: Boolean) =
    setATTCharacteristicValue(ATTHandles.LOUD_SOUND_REDUCTION, byteArrayOf(if (enabled) 1 else 0))

@Composable
internal fun LoudSoundReductionToggle(device: AirPodsViewModel, state: AirPodsUiState, title: Int? = null) {
    StyledToggle(
        title = title?.let { stringResource(it) },
        label = stringResource(R.string.loud_sound_reduction),
        description = stringResource(R.string.loud_sound_reduction_description),
        checked = state.loudSoundReductionEnabled,
        onCheckedChange = device::setLoudSoundReduction,
        enabled = state.isPremium
    )
}

@Composable
internal fun DeviceControlToggle(
    device: AirPodsViewModel?, state: AirPodsUiState, command: ControlCommandIdentifiers,
    label: Int, description: Int? = null, title: Int? = null, enabled: Boolean = state.isPremium
) {
    StyledToggle(
        title = title?.let { stringResource(it) },
        label = stringResource(label),
        description = description?.let { stringResource(it) },
        checked = state.controlStates[command]?.firstOrNull()?.toInt() == 1,
        onCheckedChange = { device?.setControlCommandBoolean(command, it) },
        enabled = enabled
    )
}
