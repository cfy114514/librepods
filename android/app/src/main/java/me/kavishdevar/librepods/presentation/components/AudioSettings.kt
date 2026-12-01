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

@file:OptIn(ExperimentalEncodingApi::class)

package me.kavishdevar.librepods.presentation.components

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import me.kavishdevar.librepods.R
import kotlin.io.encoding.ExperimentalEncodingApi

@Composable
fun AudioSettings(
    adaptiveVolumeCapability: Boolean,
    conversationalAwarenessCapability: Boolean,
    loudSoundReductionCapability: Boolean,
    adaptiveAudioCapability: Boolean,
    customEqCapability: Boolean,

    adaptiveVolumeChecked: Boolean,
    onAdaptiveVolumeCheckedChange: (Boolean) -> Unit,

    conversationalAwarenessChecked: Boolean,
    onConversationalAwarenessCheckedChange: (Boolean) -> Unit,

    loudSoundReductionChecked: Boolean,
    onLoudSoundReductionCheckedChange: (Boolean) -> Unit,

    navigateToAdaptiveStrength: () -> Unit,
    navigateToEqualizer: () -> Unit,

    vendorIdHook: Boolean,
    isPremium: Boolean
) {
    if (adaptiveVolumeCapability || conversationalAwarenessCapability || loudSoundReductionCapability || adaptiveAudioCapability) {
        StyledList(title = stringResource(R.string.audio)) {
            if (adaptiveVolumeCapability) {
                ToggleOption(R.string.personalized_volume, adaptiveVolumeChecked, onAdaptiveVolumeCheckedChange,
                    R.string.personalized_volume_description, enabled = isPremium)
            }
            if (conversationalAwarenessCapability) {
                ToggleOption(R.string.conversational_awareness, conversationalAwarenessChecked, onConversationalAwarenessCheckedChange,
                    R.string.conversational_awareness_description, enabled = isPremium)
            }
            if (loudSoundReductionCapability && vendorIdHook) {
                ToggleOption(R.string.loud_sound_reduction, loudSoundReductionChecked, onLoudSoundReductionCheckedChange,
                    R.string.loud_sound_reduction_description, enabled = isPremium)
            }
            if (adaptiveAudioCapability) InfoRow(R.string.adaptive_audio, onClick = navigateToAdaptiveStrength)
            if (customEqCapability) InfoRow(R.string.equalizer, onClick = navigateToEqualizer)
        }
    }
}
