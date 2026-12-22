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
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import me.kavishdevar.librepods.R
import me.kavishdevar.librepods.presentation.components.StyledList
import me.kavishdevar.librepods.presentation.components.StyledListItem
import me.kavishdevar.librepods.presentation.viewmodel.AirPodsViewModel

@Composable
fun VersionScreen(viewModel: AirPodsViewModel) {
    val state by viewModel.uiState.collectAsState()
    val device = state.device

    SettingsColumn(Modifier.settingsSurface()) {
        val title = stringResource(R.string.version)
        StyledList(title = title) {
            listOf(device?.version1, device?.version2, device?.version3).forEachIndexed { index, version ->
                StyledListItem(name = "$title ${index + 1}", description = version.orEmpty(), enabled = false)
            }
        }
    }
}
