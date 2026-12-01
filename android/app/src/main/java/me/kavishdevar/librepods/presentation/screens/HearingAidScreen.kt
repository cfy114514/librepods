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

import android.util.Log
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
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import dev.chrisbanes.haze.materials.ExperimentalHazeMaterialsApi
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import me.kavishdevar.librepods.R
import me.kavishdevar.librepods.bluetooth.AACPManager.Companion.ControlCommandIdentifiers
import me.kavishdevar.librepods.data.parseTransparencySettingsResponse
import me.kavishdevar.librepods.data.sendTransparencySettings
import me.kavishdevar.librepods.presentation.components.ConfirmationDialog
import me.kavishdevar.librepods.presentation.components.StyledList
import me.kavishdevar.librepods.presentation.components.StyledListItem
import me.kavishdevar.librepods.presentation.components.StyledToggle
import me.kavishdevar.librepods.presentation.viewmodel.AirPodsViewModel

private const val TAG = "AccessibilitySettings"

@OptIn(ExperimentalHazeMaterialsApi::class)
@Composable
fun HearingAidScreen(viewModel: AirPodsViewModel, onNavigateHearingAidAdjustments: () -> Unit, onNavigateHearingTest: () -> Unit) {
    val state by viewModel.uiState.collectAsState()
    val backdrop = rememberLayerBackdrop()
    val showDialog = remember { mutableStateOf(false) }
    var initialLoad by remember { mutableStateOf(true) }
    val aid = ControlCommandIdentifiers.HEARING_AID
    val assist = ControlCommandIdentifiers.HEARING_ASSIST_CONFIG
    var enabled by remember {
        mutableStateOf(state.controlStates[aid]?.getOrNull(1) == 1.toByte() &&
            state.controlStates[assist]?.getOrNull(0) == 1.toByte())
    }
    fun send(mode: Byte) {
        viewModel.setControlCommandValue(aid, byteArrayOf(1, mode))
        viewModel.setControlCommandByte(assist, mode)
    }

    ScrollableSettingsPage(spacing = 12.dp, modifier = Modifier.layerBackdrop(backdrop)) {
        LaunchedEffect(enabled) {
            when {
                initialLoad -> initialLoad = false
                enabled -> showDialog.value = true
                else -> send(2)
            }
        }
        val hearingAid = stringResource(R.string.hearing_aid)
        StyledList(title = hearingAid, description = stringResource(R.string.hearing_aid_description)) {
            StyledToggle(label = hearingAid, checked = enabled, onCheckedChange = { enabled = it })
            StyledListItem(name = stringResource(R.string.adjustments), onClick = onNavigateHearingAidAdjustments)
        }
        StyledListItem(name = stringResource(R.string.update_hearing_test), onClick = onNavigateHearingTest)
    }
    ConfirmationDialog(showDialog, "Enable Hearing Aid",
        "Enabling Hearing Aid will disable Headphone Accommodation and Customized Transparency Mode.",
        onConfirm = {
            showDialog.value = false
            send(1)
            enabled = true
            CoroutineScope(Dispatchers.IO).launch {
                try {
                    if (state.hearingAidData.isEmpty()) {
                        Log.w(TAG, "read failed")
                        return@launch
                    }
                    val parsed = parseTransparencySettingsResponse(state.hearingAidData)
                    if (parsed == null) {
                        Log.w(TAG, "transparency parse failed")
                        return@launch
                    }
                    sendTransparencySettings(viewModel::setATTCharacteristicValue, parsed.copy(enabled = false))
                } catch (e: Exception) {
                    Log.e(TAG, "Error disabling transparency: ${e.message}")
                }
            }
        },
        onDismiss = { enabled = false; showDialog.value = false },
        backdrop = backdrop
    )
}
