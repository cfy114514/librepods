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

@file:OptIn(ExperimentalStdlibApi::class, ExperimentalEncodingApi::class)

package me.kavishdevar.librepods.presentation.screens

import android.util.Log
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import dev.chrisbanes.haze.materials.ExperimentalHazeMaterialsApi
import me.kavishdevar.librepods.R
import me.kavishdevar.librepods.data.NoiseControlMode
import me.kavishdevar.librepods.bluetooth.AACPManager
import me.kavishdevar.librepods.data.StemAction
import me.kavishdevar.librepods.presentation.components.ListItemOrientation
import me.kavishdevar.librepods.presentation.components.StyledList
import me.kavishdevar.librepods.presentation.components.StyledListItem
import me.kavishdevar.librepods.presentation.viewmodel.AirPodsViewModel
import kotlin.experimental.and
import kotlin.io.encoding.ExperimentalEncodingApi

@ExperimentalHazeMaterialsApi
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LongPress(viewModel: AirPodsViewModel, name: String, navigateToPurchase: () -> Unit) {
    val state by viewModel.uiState.collectAsState()

    val modesByte = state.controlStates[AACPManager.Companion.ControlCommandIdentifiers.LISTENING_MODE_CONFIGS]?.get(0) ?: 0

    Log.d("PressAndHoldSettingsScreen", "Current modes state: ${modesByte.toString(2)}")
    Log.d("PressAndHoldSettingsScreen", "Off mode: ${(modesByte and 0x01) != 0.toByte()}")
    Log.d("PressAndHoldSettingsScreen", "Transparency mode: ${(modesByte and 0x04) != 0.toByte()}")
    Log.d("PressAndHoldSettingsScreen", "Noise Cancellation mode: ${(modesByte and 0x02) != 0.toByte()}")
    Log.d("PressAndHoldSettingsScreen", "Adaptive mode: ${(modesByte and 0x08) != 0.toByte()}")

    val longPressAction = if (name.lowercase() == "left") state.leftAction else state.rightAction

    val scrollState = rememberScrollState()

    SettingsColumn(modifier = Modifier.settingsSurface().verticalScroll(scrollState).padding(top = 8.dp)) {
        val actions = listOf(StemAction.CYCLE_NOISE_CONTROL_MODES, StemAction.DIGITAL_ASSISTANT)
        ChoiceList(
            labels = listOf(stringResource(R.string.noise_control), stringResource(R.string.digital_assistant)),
            selected = { actions[it] == longPressAction },
            enabled = { actions[it] != StemAction.DIGITAL_ASSISTANT || state.isPremium }
        ) { viewModel.setLongPressAction(name, actions[it]) }

        PremiumPrompt(!state.isPremium, navigateToPurchase, before = 24.dp)

        if (longPressAction == StemAction.CYCLE_NOISE_CONTROL_MODES) {
            Spacer(modifier = Modifier.height(32.dp))

            val currentByte = state.controlStates[AACPManager.Companion.ControlCommandIdentifiers.LISTENING_MODE_CONFIGS]?.get(0)?.toInt() ?: 0

            StyledList(
                title = stringResource(R.string.noise_control),
                description = stringResource(R.string.press_and_hold_noise_control_description)
            ) {
                for (mode in NoiseControlMode.displayOrder) {
                    if (mode == NoiseControlMode.OFF && !state.offListeningMode) continue
                    StyledListItem(
                        name = stringResource(mode.labelRes),
                        description = stringResource(mode.descriptionRes),
                        selected = (currentByte and mode.bit) != 0,
                        onClick = { viewModel.toggleListeningMode(mode.bit) },
                        orientation = ListItemOrientation.Vertical,
                        leadingContent = {
                            Icon(
                                painter = painterResource(mode.iconRes),
                                contentDescription = "Icon",
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.height(42.dp).wrapContentWidth()
                            )
                        }
                    )
                }
            }
        }
    }
}
