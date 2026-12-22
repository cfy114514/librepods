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

import me.kavishdevar.librepods.core.devices.AppleSettings
import me.kavishdevar.librepods.presentation.components.primitives.StyledListItemOrientation
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import me.kavishdevar.librepods.R
import me.kavishdevar.librepods.presentation.components.primitives.StyledList
import me.kavishdevar.librepods.presentation.components.primitives.StyledScaffold
import me.kavishdevar.librepods.presentation.components.primitives.StyledToggle
import me.kavishdevar.librepods.presentation.components.primitives.styledListItem
import me.kavishdevar.librepods.presentation.viewmodel.AppleViewModel

@Composable
fun ProxConnectSettingsRoute(
    viewModel: AppleViewModel,
    navigateBack: (() -> Unit)?,
) {
    val uiState by viewModel.uiState.collectAsState()

    ProxConnectSettingsScreen(navigateBack, uiState.settings, viewModel::updateSettings)
}

@Composable
internal fun ProxConnectSettingsScreen(
    navigateBack: (() -> Unit)?,
    settings: AppleSettings,
    update: ((AppleSettings) -> AppleSettings) -> Unit
) {
    val scrollState = rememberScrollState()

    StyledScaffold(
        title = stringResource(R.string.prox_connect_settings),
        navigateBack = navigateBack
    ) { topPadding, bottomPadding ->
        Column(
            modifier = Modifier
                .padding(horizontal = 16.dp)
                .verticalScroll(scrollState),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Spacer(modifier = Modifier.height(topPadding))

            StyledToggle(
                label = stringResource(R.string.always_connect_when_disconnected),
                description = stringResource(R.string.always_connect_when_disconnected_description),
                checked = settings.alwaysConnectWhenAccessoryDisconnected,
                onCheckedChange = { enabled -> update { it.copy(alwaysConnectWhenAccessoryDisconnected = enabled) } }
            )

            StyledList(
                title = stringResource(R.string.prox_connect_on_phone),
                description = stringResource(R.string.prox_connect_on_phone_description)
            ) {
                styledListItem(
                    contentText = stringResource(R.string.prox_disconnected_label),
                    selected = settings.connectOnPhoneWhenAccessoryDisconnected,
                    onClick = { update { it.copy(connectOnPhoneWhenAccessoryDisconnected = !it.connectOnPhoneWhenAccessoryDisconnected) } }
                )
                styledListItem(
                    contentText = stringResource(R.string.prox_idle_label),
                    selected = settings.connectOnPhoneWhenAccessoryIdle,
                    onClick = { update { it.copy(connectOnPhoneWhenAccessoryIdle = !it.connectOnPhoneWhenAccessoryIdle) } }
                )
                styledListItem(
                    contentText = stringResource(R.string.prox_music_label),
                    selected = settings.connectOnPhoneWhenAccessoryMusic,
                    onClick = { update { it.copy(connectOnPhoneWhenAccessoryMusic = !it.connectOnPhoneWhenAccessoryMusic) } }
                )
                styledListItem(
                    contentText = stringResource(R.string.prox_call_phone),
                    supportingText = stringResource(R.string.prox_call_warning),
                    orientation = StyledListItemOrientation.Vertical,
                    selected = settings.connectOnPhoneWhenAccessoryCall,
                    onClick = { update { it.copy(connectOnPhoneWhenAccessoryCall = !it.connectOnPhoneWhenAccessoryCall) } }
                )
            }

            StyledList(
                title = stringResource(R.string.prox_connect_on_media),
                description = stringResource(R.string.prox_connect_on_media_description)
            ) {
                styledListItem(
                    contentText = stringResource(R.string.prox_disconnected_label),
                    selected = settings.connectOnMediaWhenAccessoryDisconnected,
                    onClick = { update { it.copy(connectOnMediaWhenAccessoryDisconnected = !it.connectOnMediaWhenAccessoryDisconnected) } }
                )
                styledListItem(
                    contentText = stringResource(R.string.prox_idle_label),
                    selected = settings.connectOnMediaWhenAccessoryIdle,
                    onClick = { update { it.copy(connectOnMediaWhenAccessoryIdle = !it.connectOnMediaWhenAccessoryIdle) } }
                )
                styledListItem(
                    contentText = stringResource(R.string.prox_music_label),
                    selected = settings.connectOnMediaWhenAccessoryMusic,
                    onClick = { update { it.copy(connectOnMediaWhenAccessoryMusic = !it.connectOnMediaWhenAccessoryMusic) } }
                )
                styledListItem(
                    contentText = stringResource(R.string.prox_call_media),
                    supportingText = stringResource(R.string.prox_call_warning),
                    orientation = StyledListItemOrientation.Vertical,
                    selected = settings.connectOnMediaWhenAccessoryCall,
                    onClick = { update { it.copy(connectOnMediaWhenAccessoryCall = !it.connectOnMediaWhenAccessoryCall) } }
                )
            }

            Spacer(modifier = Modifier.height(bottomPadding))
        }
    }
}
