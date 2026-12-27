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

package me.kavishdevar.librepods.presentation.components.apple

import android.os.Build
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import me.kavishdevar.librepods.R
import me.kavishdevar.librepods.core.devices.AppleSettings
import me.kavishdevar.librepods.presentation.components.primitives.StyledButton
import me.kavishdevar.librepods.presentation.components.primitives.StyledList
import me.kavishdevar.librepods.presentation.components.primitives.StyledSlider
import me.kavishdevar.librepods.presentation.components.primitives.styledListItem
import me.kavishdevar.librepods.presentation.components.primitives.styledToggle
import java.text.NumberFormat

@Composable
fun AudioSettings(
    adaptiveVolumeCapability: Boolean,
    conversationAwarenessCapability: Boolean,
    loudSoundReductionCapability: Boolean,
    customEqCapability: Boolean,

    adaptiveVolumeChecked: Boolean,
    onAdaptiveVolumeCheckedChange: (Boolean) -> Unit,

    conversationAwarenessChecked: Boolean,
    onConversationAwarenessCheckedChange: (Boolean) -> Unit,

    loudSoundReductionChecked: Boolean,
    loudSoundReady: Boolean,
    onLoudSoundReductionCheckedChange: (Boolean) -> Unit,

    navigateToEqualizer: () -> Unit,
    navigateToMediaEqualizer: (() -> Unit)? = null,

    vendorIdHook: Boolean,
    isPremium: Boolean
) {
    if (adaptiveVolumeCapability || conversationAwarenessCapability || (loudSoundReductionCapability && vendorIdHook) ||
        customEqCapability || navigateToMediaEqualizer != null
    ) {
        StyledList(title = stringResource(R.string.audio)) {
            if (adaptiveVolumeCapability) {
                styledToggle(
                    label = stringResource(R.string.personalized_volume),
                    description = stringResource(R.string.personalized_volume_description),
                    checked = adaptiveVolumeChecked,
                    onCheckedChange = onAdaptiveVolumeCheckedChange,
                    enabled = isPremium,
                )
            }

            if (conversationAwarenessCapability) {
                styledToggle(
                    label = stringResource(R.string.conversation_awareness),
                    description = stringResource(R.string.conversation_awareness_description),
                    checked = conversationAwarenessChecked,
                    onCheckedChange = onConversationAwarenessCheckedChange,
                    enabled = isPremium,
                )
            }

            if (loudSoundReductionCapability && vendorIdHook) {
                styledToggle(
                    label = stringResource(R.string.loud_sound_reduction),
                    description = stringResource(R.string.loud_sound_reduction_description),
                    checked = loudSoundReductionChecked,
                    onCheckedChange = onLoudSoundReductionCheckedChange,
                    enabled = isPremium && loudSoundReady,
                )
            }

            if (customEqCapability) {
                styledListItem(
                    contentText = stringResource(R.string.equalizer),
                    onClick = navigateToEqualizer,
                )
            }
            if (navigateToMediaEqualizer != null) {
                styledListItem(
                    contentText = stringResource(R.string.media_eq),
                    supportingText = stringResource(R.string.media_eq_summary),
                    onClick = navigateToMediaEqualizer
                )
            }
        }
    }
}

@Composable
internal fun ConversationControls(
    settings: AppleSettings,
    hasSeparateEarbuds: Boolean,
    volumeWarning: Boolean = false,
    restoreVolume: (() -> Unit)? = null,
    update: ((AppleSettings) -> AppleSettings) -> Unit
) {
    val pause = settings.conversationAwarenessPauseMusicEnabled
    val normal = settings.conversationAwarenessVolume.toInt().coerceIn(0, 100)
    val reduced = settings.conversationAwarenessReducedVolume.toInt().coerceIn(0, normal)
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        val warning = if (!pause && volumeWarning) stringResource(
            if (Build.VERSION.SDK_INT >= 37) R.string.conversation_volume_background
            else R.string.conversation_volume_unconfirmed
        ) else null
        StyledList(title = stringResource(R.string.conversation_awareness), description = warning) {
            if (hasSeparateEarbuds) {
                styledToggle(
                    label = stringResource(R.string.conversation_only_both),
                    description = stringResource(R.string.conversation_only_both_description),
                    checked = settings.conversationAwarenessBothBudsOnly,
                    onCheckedChange = { enabled -> update { it.copy(conversationAwarenessBothBudsOnly = enabled) } }
                )
            }
            styledToggle(
                label = stringResource(R.string.conversation_awareness_pause_music),
                description = stringResource(R.string.conversation_awareness_pause_music_description),
                checked = pause,
                onCheckedChange = { enabled -> update { it.copy(conversationAwarenessPauseMusicEnabled = enabled) } }
            )
        }
        if (!pause) {
            val relative = settings.relativeConversationAwarenessVolumeEnabled
            StyledList(
                title = stringResource(R.string.conversation_volume_basis),
                description = stringResource(
                    R.string.conversation_disable_hint,
                    stringResource(R.string.conversation_awareness),
                    stringResource(R.string.audio)
                )
            ) {
                styledListItem(
                    contentText = stringResource(R.string.conversation_volume_before),
                    selected = relative,
                    onClick = { if (!relative) update { it.copy(relativeConversationAwarenessVolumeEnabled = true) } }
                )
                styledListItem(
                    contentText = stringResource(R.string.conversation_volume_maximum),
                    selected = !relative,
                    onClick = { if (relative) update { it.copy(relativeConversationAwarenessVolumeEnabled = false) } }
                )
            }
            val locale = LocalConfiguration.current.locales[0]
            val percent = remember(locale) { NumberFormat.getPercentInstance(locale) }
            val zero = remember(percent) { percent.format(0) }
            val full = remember(percent) { percent.format(1) }
            val initial = remember(percent, normal) { percent.format(normal / 100.0) }
            StyledSlider(
                independent = true,
                label = stringResource(R.string.conversation_initial, normal),
                startLabel = zero,
                endLabel = full,
                progressDescription = initial,
                description = if (normal == 0) stringResource(R.string.conversation_restore_hint) else null,
                value = normal.toFloat(),
                valueRange = 0f..100f,
                onValueChange = { value ->
                    val percentage = value.toInt().coerceIn(0, 100).toFloat()
                    update {
                        it.copy(
                            conversationAwarenessVolume = percentage,
                            conversationAwarenessReducedVolume = minOf(percentage, it.conversationAwarenessReducedVolume)
                        )
                    }
                }
            )
            if (normal > 0) {
                StyledSlider(
                    independent = true,
                    label = stringResource(R.string.conversation_reduced, reduced),
                    startLabel = zero,
                    endLabel = initial,
                    // 20 out of 43 is 20% volume, even though the thumb is 47% along the track.
                    progressDescription = remember(percent, reduced) { percent.format(reduced / 100.0) },
                    description = stringResource(R.string.conversation_restore_hint),
                    value = reduced.toFloat(),
                    valueRange = 0f..normal.toFloat(),
                    onValueChange = { value ->
                        update { it.copy(conversationAwarenessReducedVolume = value.toInt().coerceIn(0, normal).toFloat()) }
                    }
                )
            }
        }
        if (restoreVolume != null) {
            StyledButton(modifier = Modifier.fillMaxWidth(), onClick = restoreVolume) {
                Text(stringResource(R.string.conversation_restore_volume))
            }
        }
    }
}
