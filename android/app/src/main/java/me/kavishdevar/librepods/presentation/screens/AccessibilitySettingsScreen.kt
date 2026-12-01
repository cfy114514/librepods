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

import android.annotation.SuppressLint
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import dev.chrisbanes.haze.materials.ExperimentalHazeMaterialsApi
import me.kavishdevar.librepods.R
import me.kavishdevar.librepods.bluetooth.AACPManager.Companion.ControlCommandIdentifiers
import me.kavishdevar.librepods.data.Capability
import me.kavishdevar.librepods.presentation.components.StyledListItem
import me.kavishdevar.librepods.presentation.components.StyledSlider
import me.kavishdevar.librepods.presentation.viewmodel.AirPodsViewModel
import kotlin.io.encoding.ExperimentalEncodingApi

@SuppressLint("DefaultLocale")
@ExperimentalHazeMaterialsApi
@OptIn(ExperimentalMaterial3Api::class, ExperimentalEncodingApi::class)
@Composable
fun AccessibilitySettingsScreen(viewModel: AirPodsViewModel, navigateToPurchase: () -> Unit, navigateToTransparencyCustomization: () -> Unit) {
    val state by viewModel.uiState.collectAsState()

    val hearingAid = state.controlStates[ControlCommandIdentifiers.HEARING_AID]
    val hearingAidEnabled = hearingAid?.firstOrNull()?.toInt() == 1 && hearingAid.getOrNull(1)?.toInt() == 1

    SettingsColumn(
        modifier = Modifier.settingsSurface().verticalScroll(rememberScrollState()),
        spacing = 8.dp
    ) {
        PremiumPrompt(!state.isPremium, navigateToPurchase)

        val speedLabels = listOf(R.string.default_option, R.string.slower, R.string.slowest).map { stringResource(it) }
        val swipeLabels = listOf(R.string.default_option, R.string.longer, R.string.longest).map { stringResource(it) }
        val press = ControlCommandIdentifiers.DOUBLE_CLICK_INTERVAL
        val hold = ControlCommandIdentifiers.CLICK_HOLD_INTERVAL
        val swipe = ControlCommandIdentifiers.VOLUME_SWIPE_INTERVAL

        val swipeSelection = rememberSpeedSelection(swipeLabels, state.controlStates[swipe], firstValue = 1)
        SpeedChoices(
            R.string.press_speed, R.string.press_speed_description, speedLabels,
            rememberSpeedSelection(speedLabels, state.controlStates[press])
        ) { viewModel.setControlCommandByte(press, it) }
        SpeedChoices(
            R.string.press_and_hold_duration, R.string.press_and_hold_duration_description, speedLabels,
            rememberSpeedSelection(speedLabels, state.controlStates[hold])
        ) { viewModel.setControlCommandByte(hold, it) }

        DeviceControlToggle(viewModel, state, ControlCommandIdentifiers.ONE_BUD_ANC_MODE,
            R.string.noise_cancellation_single_airpod, R.string.noise_cancellation_single_airpod_description,
            title = R.string.noise_control)

        if (Capability.LOUD_SOUND_REDUCTION in state.capabilities && state.vendorIdHook) {
            LoudSoundReductionToggle(viewModel, state)
        }

        if (state.capabilities.contains(Capability.CUSTOM_TRANSPARENCY) && !hearingAidEnabled && state.vendorIdHook) {
            StyledListItem(
                name = stringResource(R.string.customize_transparency_mode),
                onClick = navigateToTransparencyCustomization,
                enabled = state.isPremium
            )
        }

        val deviceToneVolume = state.controlStates[ControlCommandIdentifiers.CHIME_VOLUME]
            ?.firstOrNull()?.let { (it.toInt() and 0xFF).coerceIn(0, 100).toFloat() }
        val toneVolumeValue = remember { mutableFloatStateOf(deviceToneVolume ?: 75f) }
        val toneEditor = rememberDeviceSettingsEditor<Float> {
            viewModel.setControlCommandValue(ControlCommandIdentifiers.CHIME_VOLUME,
                byteArrayOf(it.toInt().toByte(), 0x50))
        }
        LaunchedEffect(deviceToneVolume) {
            deviceToneVolume?.let { value -> toneEditor.applyDeviceUpdate { toneVolumeValue.floatValue = value } }
        }

        StyledSlider(
            label = stringResource(R.string.tone_volume),
            description = stringResource(R.string.tone_volume_description),
            value = toneVolumeValue.floatValue,
            onValueChange = {
                toneVolumeValue.floatValue = it
                toneEditor.userEdited(it)
            },
            valueRange = 0f..100f,
            snapPoints = listOf(75f),
            startIcon = "\uDBC0\uDEA1",
            endIcon = "\uDBC0\uDEA9",
            independent = true,
            enabled = state.isPremium
        )

        if (state.capabilities.contains(Capability.SWIPE_FOR_VOLUME)) {
            DeviceControlToggle(viewModel, state, ControlCommandIdentifiers.VOLUME_SWIPE_MODE,
                R.string.volume_control, R.string.volume_control_description)

            SpeedChoices(
                R.string.volume_swipe_speed, R.string.volume_swipe_speed_description, swipeLabels,
                swipeSelection, firstValue = 1
            ) { viewModel.setControlCommandByte(swipe, it) }
        }

    }
}

@Composable
private fun rememberSpeedSelection(labels: List<String>, value: ByteArray?, firstValue: Int = 0): MutableState<String> =
    remember {
        val index = (value?.firstOrNull()?.toInt() ?: firstValue) - firstValue
        mutableStateOf(labels.getOrNull(index) ?: labels.first())
    }

@Composable
private fun SpeedChoices(
    title: Int,
    description: Int,
    labels: List<String>,
    selection: MutableState<String>,
    firstValue: Int = 0,
    onSelected: (Byte) -> Unit
) {
    ChoiceList(labels, selected = { selection.value == labels[it] }, title = stringResource(title),
        description = stringResource(description)) { index ->
        selection.value = labels[index]
        onSelected((firstValue + index).toByte())
    }
}
