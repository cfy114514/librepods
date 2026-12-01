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
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.unit.dp
import me.kavishdevar.librepods.R
import me.kavishdevar.librepods.bluetooth.AACPManager.Companion.ControlCommandIdentifiers
import me.kavishdevar.librepods.presentation.viewmodel.AirPodsViewModel

@Composable
fun HearingAidAdjustmentsScreen(viewModel: AirPodsViewModel) {
    val state by viewModel.uiState.collectAsState()
    val draft = rememberHearingDraft(HearingPage.Adjustments, { state.hearingAidData }, viewModel::setATTCharacteristicValue)
    ScrollableSettingsPage(spacing = 16.dp) {
        HearingControls(draft) {
            DeviceControlToggle(viewModel, state, ControlCommandIdentifiers.HPS_GAIN_SWIPE,
                R.string.swipe_to_control_amplification, R.string.swipe_amplification_description, enabled = true)
        }
    }
}
