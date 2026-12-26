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

import me.kavishdevar.librepods.data.supportsMediaHold
import me.kavishdevar.librepods.core.devices.AirPodsModel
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import me.kavishdevar.librepods.data.AndroidStemShortcuts
import me.kavishdevar.librepods.data.StemShortcutCodec
import me.kavishdevar.librepods.data.StemShortcutDescription
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import me.kavishdevar.librepods.R
import me.kavishdevar.librepods.core.bluetooth.aacp.types.ControlCommandIdentifier
import me.kavishdevar.librepods.core.data.StemAction
import me.kavishdevar.librepods.presentation.components.apple.stemActionLabel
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
import me.kavishdevar.librepods.data.supportsSeparateListeningModes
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
    var picker by rememberSaveable(bud) { mutableStateOf(false) }
    val selectedTarget = if (left) settings.leftShortcut else settings.rightShortcut
    val target = remember(selectedTarget) { StemShortcutCodec.decode(selectedTarget) }
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val description by produceState<StemShortcutDescription?>(null, context, target, lifecycle) {
        value = null
        if (target != null) lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            value = withContext(Dispatchers.IO) { AndroidStemShortcuts(context).describe(target) }
        }
    }
    val shortcutLabel = description?.let {
        if (it.available) it.label
        else it.label + "\n" + stringResource(R.string.stem_shortcut_target_unavailable)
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

            LongPressActions(
                bud = bud,
                model = uiState.metadata.model,
                action = longPressAction,
                premium = uiState.isPremium,
                shortcutLabel = shortcutLabel,
                onChoose = viewModel::setLongPressAction,
                onPickShortcut = { picker = true }
            )

            if (picker && uiState.isPremium) {
                ShortcutPicker(target, { picker = false }) { choice ->
                    val value = StemShortcutCodec.encode(choice)
                    if (picker && value != null && viewModel.billingManager.provider.isPremium.value) {
                        viewModel.updateSettings {
                            if (left) it.copy(leftLongPressAction = StemAction.CUSTOM_SHORTCUT, leftShortcut = value)
                            else it.copy(rightLongPressAction = StemAction.CUSTOM_SHORTCUT, rightShortcut = value)
                        }
                        picker = false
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
                val supportsSeparate = uiState.metadata.model.supportsSeparateListeningModes()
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

private val longPressOptions = listOf(
    StemAction.CYCLE_listening_mode_MODES,
    StemAction.DIGITAL_ASSISTANT,
    StemAction.CUSTOM_SHORTCUT,
    StemAction.PLAY_PAUSE,
    StemAction.PREVIOUS_TRACK,
    StemAction.NEXT_TRACK,
    StemAction.VOLUME_DOWN,
    StemAction.VOLUME_UP
)

@Composable
internal fun LongPressActions(
    bud: StemShortcutSide,
    model: AirPodsModel,
    action: StemAction,
    premium: Boolean,
    shortcutLabel: String?,
    onChoose: (String, StemAction) -> Unit,
    onPickShortcut: () -> Unit
) {
    val mediaSupported = model.supportsMediaHold()
    val headset = action == StemAction.HEADSET_ASSISTANT
    StyledList(description = if (mediaSupported) stringResource(R.string.stem_media_scope) else null) {
        for (choice in longPressOptions) {
            val custom = choice == StemAction.CUSTOM_SHORTCUT
            val assistant = choice == StemAction.DIGITAL_ASSISTANT
            val selected = action == choice || (assistant && headset)
            val allowed = when (choice) {
                StemAction.CYCLE_listening_mode_MODES -> true
                StemAction.DIGITAL_ASSISTANT, StemAction.CUSTOM_SHORTCUT -> premium
                StemAction.PLAY_PAUSE, StemAction.PREVIOUS_TRACK, StemAction.NEXT_TRACK,
                StemAction.VOLUME_DOWN, StemAction.VOLUME_UP, StemAction.HEADSET_ASSISTANT -> premium && mediaSupported
            }
            styledListItem(
                contentText = stringResource(choice.stemActionLabel()),
                supportingText = if (custom) shortcutLabel else null,
                selected = selected,
                enabled = allowed,
                onClick = {
                    if (allowed) {
                        if (custom) onPickShortcut() else if (!selected) onChoose(bud.id, choice)
                    }
                }
            )
            if (selected && assistant && mediaSupported) {
                styledToggle(
                    label = stringResource(R.string.stem_headset_assistant),
                    description = stringResource(R.string.stem_headset_assistant_hint),
                    checked = headset,
                    enabled = premium,
                    onCheckedChange = { useHeadset ->
                        if (premium) onChoose(bud.id, if (useHeadset) StemAction.HEADSET_ASSISTANT else choice)
                    }
                )
            }
        }
    }
}
