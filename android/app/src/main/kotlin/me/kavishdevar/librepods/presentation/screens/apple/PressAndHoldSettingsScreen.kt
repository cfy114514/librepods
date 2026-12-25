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

import me.kavishdevar.librepods.core.devices.AirPodsSpecs
import me.kavishdevar.librepods.core.devices.BaseCapability
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import me.kavishdevar.librepods.R
import me.kavishdevar.librepods.core.bluetooth.aacp.types.ControlCommandIdentifier
import me.kavishdevar.librepods.core.data.StemAction
import me.kavishdevar.librepods.presentation.components.primitives.StyledButton
import me.kavishdevar.librepods.presentation.components.primitives.StyledList
import me.kavishdevar.librepods.presentation.components.primitives.StyledListItemOrientation
import me.kavishdevar.librepods.presentation.components.primitives.StyledScaffold
import me.kavishdevar.librepods.presentation.components.primitives.styledListItem
import me.kavishdevar.librepods.presentation.components.primitives.styledToggle
import me.kavishdevar.librepods.presentation.viewmodel.AppleViewModel
import me.kavishdevar.librepods.data.StemShortcutSide
import me.kavishdevar.librepods.data.availableListeningModes
import me.kavishdevar.librepods.data.separateListeningModes
import me.kavishdevar.librepods.data.sideMask
import me.kavishdevar.librepods.data.toggleSideMode

@Composable
fun LongPress(
    viewModel: AppleViewModel,
    bud: StemShortcutSide,
    navigateBack: (() -> Unit)?,
    navigateToPurchase: () -> Unit
) {
    val uiState by viewModel.uiState.collectAsState()

    val state = uiState.state
    val settings = uiState.settings

    val capabilities = AirPodsSpecs.getSpec(uiState.metadata.model).baseCapabilities

    val left = bud == StemShortcutSide.LEFT
    val name = stringResource(if (left) R.string.left else R.string.right)
    val longPressAction = if (left) settings.leftLongPressAction else settings.rightLongPressAction

    val scrollState = rememberScrollState()
    val picker = androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(false) }

    val side = bud.id
    val selectedTarget = if (left) settings.leftShortcut else settings.rightShortcut
    val context = androidx.compose.ui.platform.LocalContext.current
    val description by androidx.compose.runtime.produceState<String?>(null, selectedTarget) {
        val target = me.kavishdevar.librepods.data.StemShortcutCodec.decode(selectedTarget)
        value = if (target == null) null else kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            me.kavishdevar.librepods.data.AndroidStemShortcuts(context).describe(target).label
        }
    }
    StyledScaffold(
        title = name,
        navigateBack = navigateBack
    ) { topPadding, bottomPadding ->
        Column (
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(scrollState)
                .padding(top = 8.dp)
                .padding(horizontal = 16.dp)
        ) {
            Spacer(modifier = Modifier.height(topPadding))

            StyledList {
                styledListItem(
                    contentText = stringResource(R.string.listening_mode),
                    selected = longPressAction == StemAction.CYCLE_listening_mode_MODES,
                    onClick = {
                        viewModel.setLongPressAction(
                            side,
                            StemAction.CYCLE_listening_mode_MODES
                        )
                    }
                )

                styledListItem(
                    contentText = stringResource(R.string.digital_assistant),
                    selected = longPressAction == StemAction.DIGITAL_ASSISTANT,
                    onClick = {
                        viewModel.setLongPressAction(
                            side,
                            StemAction.DIGITAL_ASSISTANT
                        )
                    },
                    enabled = uiState.isPremium
                )
                styledListItem(
                    contentText = stringResource(R.string.stem_shortcut_custom),
                    supportingText = description,
                    selected = longPressAction == StemAction.CUSTOM_SHORTCUT,
                    onClick = { picker.value = true },
                    enabled = uiState.isPremium
                )
            }

            if (picker.value && uiState.isPremium) {
                ShortcutPicker({ picker.value = false }) { target ->
                    val value = me.kavishdevar.librepods.data.StemShortcutCodec.encode(target)
                    if (value != null) {
                        viewModel.updateSettings {
                            if (left) it.copy(leftLongPressAction = StemAction.CUSTOM_SHORTCUT, leftShortcut = value)
                            else it.copy(rightLongPressAction = StemAction.CUSTOM_SHORTCUT, rightShortcut = value)
                        }
                        picker.value = false
                    }
                }
            }
            if (!uiState.isPremium) {
                Spacer(modifier = Modifier.height(24.dp))
                StyledButton(
                    onClick = navigateToPurchase,
                    backdrop = rememberLayerBackdrop(),
                    modifier = Modifier.fillMaxWidth(),
                    maxScale = 0.05f,
                    surfaceColor = MaterialTheme.colorScheme.primary
                ) {
                    Text(
                        stringResource(R.string.unlock_advanced_features),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onPrimary
                    )
                }
                Spacer(modifier = Modifier.height(16.dp))
            }

            if (longPressAction == StemAction.CYCLE_listening_mode_MODES && BaseCapability.LISTENING_MODE in capabilities) {
                Spacer(modifier = Modifier.height(32.dp))

                val shared = state.controlStates[ControlCommandIdentifier.LISTENING_MODE_CONFIGS]?.firstOrNull()?.toInt()
                val allowOff = state.controlStates[ControlCommandIdentifier.ALLOW_OFF_OPTION]?.firstOrNull() == 1.toByte()
                val modes = availableListeningModes(capabilities, allowOff)
                val supportsSeparate = BaseCapability.STEM_CONFIG in capabilities &&
                    uiState.metadata.model != me.kavishdevar.librepods.core.devices.AirPodsModel.UNKNOWN
                val local = if (supportsSeparate && uiState.isPremium) settings.sideMask(bud, modes) else null
                val currentByte = local ?: shared ?: 0
                fun toggle(bit: Int) {
                    if (local == null) viewModel.toggleListeningMode(bit)
                    else viewModel.updateSettings { it.toggleSideMode(bud, bit, modes) }
                }

                if (supportsSeparate && uiState.isPremium) {
                    StyledList {
                        styledToggle(
                            label = stringResource(R.string.separate_stem_modes, name),
                            description = stringResource(R.string.separate_stem_modes_description),
                            checked = local != null,
                            onCheckedChange = { separate ->
                                viewModel.updateSettings { it.separateListeningModes(bud, separate, shared, modes) }
                            }
                        )
                    }
                    Spacer(modifier = Modifier.height(16.dp))
                }

                StyledList(
                    title = stringResource(R.string.listening_mode),
                    description = stringResource(R.string.press_and_hold_listening_mode_description)
                ) {
                    if (allowOff) {
                        styledListItem(
                            contentText = stringResource(R.string.off),
                            supportingText = stringResource(R.string.listening_mode_off_description),
                            selected = (currentByte and 0x01) != 0,
                            onClick = {
                                toggle(0x01)
                            },
                            orientation = StyledListItemOrientation.Vertical,
                            leadingContent = {
                                Icon(
                                    painter = painterResource(R.drawable.ic_noise_cancellation),
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier
                                        .height(42.dp)
                                        .wrapContentWidth()
                                )
                            }
                        )
                    }

                    styledListItem(
                        contentText = stringResource(R.string.transparency),
                        supportingText = stringResource(R.string.listening_mode_transparency_description),
                        selected = (currentByte and 0x04) != 0,
                        onClick = {
                            toggle(0x04)
                        },
                        orientation = StyledListItemOrientation.Vertical,
                        leadingContent = {
                            Icon(
                                painter = painterResource(R.drawable.ic_transparency),
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier
                                    .height(42.dp)
                                    .wrapContentWidth()
                            )
                        }
                    )

                    if (BaseCapability.ADAPTIVE_AUDIO in capabilities) {
                        styledListItem(
                            contentText = stringResource(R.string.adaptive),
                            supportingText = stringResource(R.string.listening_mode_adaptive_description),
                            selected = (currentByte and 0x08) != 0,
                            onClick = {
                                toggle(0x08)
                            },
                            orientation = StyledListItemOrientation.Vertical,
                            leadingContent = {
                                Icon(
                                    painter = painterResource(R.drawable.ic_adaptive),
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier
                                        .height(42.dp)
                                        .wrapContentWidth()
                                )
                            }
                        )
                    }

                    styledListItem(
                        contentText = stringResource(R.string.noise_cancellation),
                        supportingText = stringResource(R.string.listening_mode_noise_cancellation_description),
                        selected = (currentByte and 0x02) != 0,
                        onClick = {
                            toggle(0x02)
                        },
                        orientation = StyledListItemOrientation.Vertical,
                        leadingContent = {
                            Icon(
                                painter = painterResource(R.drawable.ic_noise_cancellation),
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier
                                    .height(42.dp)
                                    .wrapContentWidth()
                            )
                        }
                    )
                }
            }
            Spacer(modifier = Modifier.height(bottomPadding))
        }
    }
}
