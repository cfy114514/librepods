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
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import dev.chrisbanes.haze.materials.ExperimentalHazeMaterialsApi
import me.kavishdevar.librepods.R
import me.kavishdevar.librepods.data.NoiseControlMode
import me.kavishdevar.librepods.bluetooth.AACPManager.Companion.ControlCommandIdentifiers
import me.kavishdevar.librepods.data.StemAction
import me.kavishdevar.librepods.data.StemShortcutSide
import me.kavishdevar.librepods.presentation.components.ListItemOrientation
import me.kavishdevar.librepods.presentation.components.LocalSheetPageBackdrop
import me.kavishdevar.librepods.presentation.components.StemShortcutSettings
import me.kavishdevar.librepods.presentation.components.StyledList
import me.kavishdevar.librepods.presentation.components.StyledListItem
import me.kavishdevar.librepods.presentation.components.rememberSheetPageBackdrop
import me.kavishdevar.librepods.presentation.viewmodel.AirPodsViewModel

@ExperimentalHazeMaterialsApi
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LongPress(viewModel: AirPodsViewModel, name: String, navigateToPurchase: () -> Unit) {
    val state by viewModel.uiState.collectAsState()

    val side = StemShortcutSide.fromString(name) ?: StemShortcutSide.RIGHT
    val longPressAction = if (side == StemShortcutSide.LEFT) state.leftAction else state.rightAction
    var pickerOpen by remember(side, state.demo) { mutableStateOf(false) }
    val sheetBackdrop = rememberSheetPageBackdrop(requested = pickerOpen, source = side)

    SettingsColumn(modifier = sheetBackdrop.modifier.controlChoicesSurface()) {
        ChoiceList(
            buildList {
                add(StemAction.CYCLE_NOISE_CONTROL_MODES)
                add(StemAction.DIGITAL_ASSISTANT)
                if (!state.demo) add(StemAction.CUSTOM_SHORTCUT)
            },
            label = { stemActionLabel(it) }, selected = { it == longPressAction },
            enabled = { it == StemAction.CYCLE_NOISE_CONTROL_MODES || state.isPremium }
        ) { action ->
            if (action == StemAction.CUSTOM_SHORTCUT) pickerOpen = true
            else viewModel.setLongPressAction(side.id, action)
        }

        if (!state.demo) CompositionLocalProvider(LocalSheetPageBackdrop provides sheetBackdrop) {
            StemShortcutSettings(
                side = side,
                active = longPressAction == StemAction.CUSTOM_SHORTCUT,
                enabled = state.isPremium,
                pickerOpen = pickerOpen,
                onOpenPicker = { pickerOpen = true },
                onDismissPicker = { pickerOpen = false },
                onActivate = { viewModel.setLongPressAction(side.id, StemAction.CUSTOM_SHORTCUT) },
                backdrop = sheetBackdrop.layer,
            )
        }
        if (longPressAction == StemAction.DIGITAL_ASSISTANT) {
            Spacer(Modifier.height(12.dp))
            Text(stringResource(R.string.stem_shortcut_assistant_behavior),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }

        PremiumPrompt(!state.isPremium, navigateToPurchase, before = 24.dp)

        if (longPressAction == StemAction.CYCLE_NOISE_CONTROL_MODES) {
            Spacer(modifier = Modifier.height(32.dp))

            val currentByte = state.controlStates[ControlCommandIdentifiers.LISTENING_MODE_CONFIGS]?.firstOrNull()?.toInt() ?: 0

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

@Composable
internal fun stemActionLabel(action: StemAction) = when (action) {
    StemAction.CYCLE_NOISE_CONTROL_MODES -> stringResource(R.string.noise_control)
    StemAction.DIGITAL_ASSISTANT -> stringResource(R.string.digital_assistant)
    StemAction.CUSTOM_SHORTCUT -> stringResource(R.string.stem_shortcut_custom)
    else -> "INVALID!!"
}
