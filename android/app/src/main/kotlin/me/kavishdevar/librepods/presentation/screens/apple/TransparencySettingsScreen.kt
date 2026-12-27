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

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import me.kavishdevar.librepods.R
import me.kavishdevar.librepods.core.bluetooth.att.ATTHandle
import me.kavishdevar.librepods.data.HearingSettings
import me.kavishdevar.librepods.presentation.components.primitives.StyledSlider
import me.kavishdevar.librepods.presentation.viewmodel.AppleViewModel

@Composable
fun TransparencySettingsScreen(viewModel: AppleViewModel, navigateBack: (() -> Unit)?) {
    HearingEditor(viewModel, navigateBack, ATTHandle.TRANSPARENCY, R.string.customize_transparency_mode)
}

@Composable
internal fun TransparencyBands(draft: HearingSettings, target: HearingTarget, edit: (HearingSettings) -> Unit) {
    Text(stringResource(R.string.equalizer), style = MaterialTheme.typography.titleMedium)
    target.channel(draft).eq.forEachIndexed { band, value ->
        StyledSlider(
            label = stringResource(R.string.att_band, band + 1, value),
            independent = true,
            value = value.coerceIn(0f, 100f),
            valueRange = 0f..100f,
            onValueChange = { gain ->
                edit(target.edit(draft) { ear -> ear.copy(eq = ear.eq.copyOf().apply { set(band, gain) }) })
            }
        )
    }
}
