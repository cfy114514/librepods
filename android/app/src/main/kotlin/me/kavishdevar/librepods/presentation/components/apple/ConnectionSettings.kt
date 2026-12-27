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
import androidx.compose.ui.res.stringResource
import me.kavishdevar.librepods.R
import me.kavishdevar.librepods.presentation.components.primitives.StyledList
import me.kavishdevar.librepods.presentation.components.primitives.styledListItem
import me.kavishdevar.librepods.presentation.components.primitives.styledToggle

@Composable
fun ConnectionSettings(
    automaticEarDetectionEnabled: Boolean,
    onAutomaticEarDetectionChanged: (Boolean) -> Unit,
    automaticConnectionEnabled: Boolean,
    onAutomaticConnectionChanged: (Boolean) -> Unit,
    disconnectWhenNotWearing: Boolean,
    onDisconnectWhenNotWearingChanged: (Boolean) -> Unit,

    navigateToProxConnectSettings: () -> Unit
) {
    StyledList {
        styledToggle(
            label = stringResource(R.string.ear_detection),
            checked = automaticEarDetectionEnabled,
            onCheckedChange = onAutomaticEarDetectionChanged
        )

        styledToggle(
            label = stringResource(R.string.automatically_connect),
            description = stringResource(R.string.automatically_connect_description),
            checked = automaticConnectionEnabled,
            onCheckedChange = onAutomaticConnectionChanged
        )

        styledToggle(
            label = stringResource(R.string.disconnect_when_not_wearing),
            description = if (automaticEarDetectionEnabled) {
                stringResource(R.string.disconnect_when_not_wearing_description)
            } else {
                stringResource(R.string.disconnect_when_not_wearing_inactive, stringResource(R.string.ear_detection))
            },
            checked = disconnectWhenNotWearing,
            onCheckedChange = onDisconnectWhenNotWearingChanged
        )

        styledListItem(
            contentText = stringResource(R.string.prox_connect_settings),
            onClick = navigateToProxConnectSettings
        )
    }
}
