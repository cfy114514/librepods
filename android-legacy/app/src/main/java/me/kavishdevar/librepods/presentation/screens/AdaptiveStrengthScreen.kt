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

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import me.kavishdevar.librepods.R
import me.kavishdevar.librepods.bluetooth.AACPManager
import me.kavishdevar.librepods.presentation.components.StyledSlider
import me.kavishdevar.librepods.presentation.viewmodel.AirPodsViewModel

@Composable
fun AdaptiveStrengthScreen(viewModel: AirPodsViewModel, navigateToPurchase: () -> Unit) {
    val state by viewModel.uiState.collectAsState()

    SettingsColumn(
        modifier = Modifier.settingsSurface(),
        spacing = 16.dp
    ) {
        PremiumPrompt(!state.isPremium, navigateToPurchase)
        val deviceValue = 100f - (
            state.controlStates[AACPManager.Companion.ControlCommandIdentifiers.AUTO_ANC_STRENGTH]
                ?.getOrNull(0)?.toFloat() ?: 50f
            )
        val sliderValue = remember {
            mutableFloatStateOf(deviceValue)
        }
        var userEdited by remember { mutableStateOf(false) }
        var pendingDeviceValue by remember { mutableStateOf<Int?>(null) }
        val latestDeviceValue by rememberUpdatedState(deviceValue)
        LaunchedEffect(deviceValue) {
            val actualWireValue = (100f - deviceValue).toInt()
            if (pendingDeviceValue == actualWireValue) {
                pendingDeviceValue = null
                userEdited = false
                sliderValue.floatValue = latestDeviceValue
            } else if (!userEdited) {
                sliderValue.floatValue = deviceValue
            }
        }
        LaunchedEffect(pendingDeviceValue) {
            val pending = pendingDeviceValue ?: return@LaunchedEffect
            delay(2500)
            if (pendingDeviceValue == pending) {
                pendingDeviceValue = null
                userEdited = false
                sliderValue.floatValue = latestDeviceValue
            }
        }
        var job by remember { mutableStateOf<Job?>(null) }
        val scope = rememberCoroutineScope()
        StyledSlider(
            label = stringResource(R.string.customize_adaptive_audio),
            value = sliderValue.floatValue,
            onValueChange = {
                userEdited = true
                pendingDeviceValue = (100f - it).toInt()
                sliderValue.floatValue = it
                job?.cancel()
                job = scope.launch {
                    delay(150)
                    viewModel.setControlCommandValue(
                        AACPManager.Companion.ControlCommandIdentifiers.AUTO_ANC_STRENGTH,
                        byteArrayOf((100 - it).toInt().toByte())
                    )
                }
            },
            valueRange = 0f..100f,
            snapPoints = listOf(0f, 50f, 100f),
            startIcon = "􀊥",
            endIcon = "􀊩",
            independent = true,
            description = stringResource(R.string.adaptive_audio_description),
            enabled = state.isPremium
        )
    }
}
