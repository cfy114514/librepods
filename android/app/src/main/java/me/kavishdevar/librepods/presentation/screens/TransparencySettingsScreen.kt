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

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLocale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import me.kavishdevar.librepods.R
import me.kavishdevar.librepods.presentation.components.StyledToggle
import me.kavishdevar.librepods.presentation.viewmodel.AirPodsViewModel

@Composable
fun TransparencySettingsScreen(viewModel: AirPodsViewModel) {
    val state by viewModel.uiState.collectAsState()
    ScrollableSettingsPage(spacing = 12.dp) {
        val draft = rememberHearingDraft(HearingPage.Transparency, { state.transparencyData }, viewModel::setATTCharacteristicValue)
        if (!state.vendorIdHook) return@ScrollableSettingsPage

        StyledToggle(label = stringResource(R.string.transparency_mode), checked = draft.value.enabled,
            description = stringResource(R.string.customize_transparency_mode_description),
            onCheckedChange = { draft.edit { copy(enabled = it) } })
        HearingControls(draft)
        Text(stringResource(R.string.equalizer), style = MaterialTheme.typography.titleMedium)
        repeat(8) { index ->
            val band = stringResource(R.string.band_label, index + 1)
            val value = draft.value.leftEq[index]
            val level = String.format(LocalLocale.current.platformLocale, "%.2f", value)
            Text("$band · $level", style = MaterialTheme.typography.bodyMedium)
            Slider(value = value, onValueChange = { draft.editBand(left = true, index, it) },
                valueRange = 0f..100f, modifier = Modifier.fillMaxWidth().semantics {
                    contentDescription = band
                    stateDescription = level
                })
        }
    }
}
