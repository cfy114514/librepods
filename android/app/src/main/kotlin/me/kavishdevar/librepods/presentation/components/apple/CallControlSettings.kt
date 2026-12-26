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

import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import me.kavishdevar.librepods.R
import me.kavishdevar.librepods.data.CallAction
import me.kavishdevar.librepods.presentation.components.primitives.StyledList
import me.kavishdevar.librepods.presentation.components.primitives.StyledListItemOrientation
import me.kavishdevar.librepods.presentation.components.primitives.styledListItem

internal val CallAction.title get() = if (this == CallAction.MUTE) R.string.mute_unmute else R.string.hang_up

@Composable
internal fun CallControlSettings(
    singlePress: CallAction?,
    navigateToCallControlScreen: (CallAction) -> Unit,
) {
    val layout = if (LocalDensity.current.fontScale >= 1.3f) StyledListItemOrientation.Vertical
        else StyledListItemOrientation.Horizontal
    StyledList(title = stringResource(R.string.call_controls)) {
        styledListItem(
            contentText = stringResource(R.string.answer_call),
            supportingText = stringResource(R.string.press_once),
            orientation = layout,
            enabled = false
        )
        for (action in CallAction.entries) {
            styledListItem(
                contentText = stringResource(action.title),
                supportingText = stringResource(when (singlePress) {
                    null -> R.string.connection_health_unknown
                    action -> R.string.press_once
                    else -> R.string.press_twice
                }),
                orientation = layout,
                onClick = { navigateToCallControlScreen(action) }
            )
        }
    }
}
