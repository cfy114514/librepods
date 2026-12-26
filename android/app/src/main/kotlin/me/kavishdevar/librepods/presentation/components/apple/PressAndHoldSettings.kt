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

import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import me.kavishdevar.librepods.R
import me.kavishdevar.librepods.core.data.StemAction
import me.kavishdevar.librepods.presentation.components.primitives.StyledList
import me.kavishdevar.librepods.presentation.components.primitives.styledListItem

@StringRes
internal fun StemAction.stemActionLabel(): Int = when (this) {
    StemAction.CYCLE_listening_mode_MODES -> R.string.listening_mode
    StemAction.DIGITAL_ASSISTANT -> R.string.digital_assistant
    StemAction.HEADSET_ASSISTANT -> R.string.stem_headset_assistant
    StemAction.CUSTOM_SHORTCUT -> R.string.stem_shortcut_custom
    StemAction.PLAY_PAUSE -> R.string.stem_media_play_pause
    StemAction.PREVIOUS_TRACK -> R.string.stem_media_previous
    StemAction.NEXT_TRACK -> R.string.stem_media_next
    StemAction.VOLUME_DOWN -> R.string.stem_volume_down
    StemAction.VOLUME_UP -> R.string.stem_volume_up
}

@Composable
fun PressAndHoldSettings(
    leftAction: StemAction,
    rightAction: StemAction,
    navigateToLeftLongPress: () -> Unit,
    navigateToRightLongPress: () -> Unit
) {
    StyledList(
        title = stringResource(R.string.press_and_hold_airpods)
    ) {
        styledListItem(
            contentText = stringResource(R.string.left),
            supportingText = stringResource(leftAction.stemActionLabel()),
            onClick = navigateToLeftLongPress
        )
        styledListItem(
            contentText = stringResource(R.string.right),
            supportingText = stringResource(rightAction.stemActionLabel()),
            onClick = navigateToRightLongPress,
        )
    }
}
