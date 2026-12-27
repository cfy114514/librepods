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

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import me.kavishdevar.librepods.LibrePodsApplication
import me.kavishdevar.librepods.R
import me.kavishdevar.librepods.core.bluetooth.ble.BLEManager.ScanStatus
import me.kavishdevar.librepods.core.devices.AirPodsModel
import me.kavishdevar.librepods.core.devices.AirPodsSpec
import me.kavishdevar.librepods.core.devices.AirPodsSpecs
import me.kavishdevar.librepods.core.devices.Battery
import me.kavishdevar.librepods.core.devices.ConnectionState
import me.kavishdevar.librepods.core.devices.LidReport
import me.kavishdevar.librepods.core.devices.hasSameState
import me.kavishdevar.librepods.database.app.AppSettingsEntity
import me.kavishdevar.librepods.presentation.components.apple.modelTitle
import me.kavishdevar.librepods.presentation.components.primitives.StyledList
import me.kavishdevar.librepods.presentation.components.primitives.StyledScaffold
import me.kavishdevar.librepods.presentation.components.primitives.styledListItem
import me.kavishdevar.librepods.presentation.components.primitives.styledToggle
import me.kavishdevar.librepods.presentation.navigation.Screen
import me.kavishdevar.librepods.presentation.screens.canFindNearby
import me.kavishdevar.librepods.presentation.screens.settings.OverlayButton
import me.kavishdevar.librepods.presentation.screens.settings.OverlayPreviewAction
import me.kavishdevar.librepods.presentation.screens.settings.PreviewSurface
import me.kavishdevar.librepods.presentation.screens.settings.proxcard.CardSample
import me.kavishdevar.librepods.presentation.screens.settings.proxcard.rememberProximityCardPreview
import me.kavishdevar.librepods.presentation.screens.settings.rememberOverlayAccess
import me.kavishdevar.librepods.presentation.screens.settings.rememberOverlayViewport
import me.kavishdevar.librepods.presentation.viewmodel.AppleUiState
import me.kavishdevar.librepods.presentation.viewmodel.AppleViewModel
import me.kavishdevar.librepods.services.LibrePodsAccessibilityService

internal data class OverlayUi(
    val model: AirPodsModel,
    val island: Boolean,
    val card: Boolean,
    val paired: Boolean,
    val report: LidReport?,
    val batteries: Set<Battery>,
    val settings: AppSettingsEntity
) {
    fun sameDisplay(next: OverlayUi): Boolean =
        if (batteries === next.batteries) this == next
        else batteries.hasSameState(next.batteries) && copy(batteries = next.batteries) == next
}

internal fun AppleUiState.overlayUi() = OverlayUi(
    metadata.model, settings.showIslandPopup, settings.showBottomSheetPopup,
    state.canFindNearby, state.lidReport, state.battery, appSettings
)

@Composable
internal fun OverlaySettingsRoute(
    viewModel: AppleViewModel,
    navigateBack: (() -> Unit)?,
    navigate: (Screen) -> Unit
) {
    val service by (LocalContext.current.applicationContext as LibrePodsApplication)
        .activeService.collectAsStateWithLifecycle()
    key(viewModel, service) {
        val ui by remember(viewModel) {
            viewModel.uiState.map { it.overlayUi() }.distinctUntilChanged(OverlayUi::sameDisplay)
        }.collectAsStateWithLifecycle(null)
        val connection by viewModel.connection.collectAsStateWithLifecycle()
        val bluetooth = service?.bluetoothEnabled?.collectAsStateWithLifecycle()?.value ?: true
        val scanner = service?.scanState?.collectAsStateWithLifecycle()?.value
        ui?.let {
            OverlaySettingsScreen(
                it, connection == ConnectionState.CONNECTED, bluetooth, scanner, navigateBack, navigate,
                onIslandChanged = { enabled -> viewModel.updateSettings { it.copy(showIslandPopup = enabled) } },
                onCardChanged = { enabled -> viewModel.updateSettings { it.copy(showBottomSheetPopup = enabled) } }
            )
        }
    }
}

@Composable
internal fun OverlaySettingsScreen(
    ui: OverlayUi,
    connected: Boolean,
    bluetooth: Boolean,
    scanner: ScanStatus?,
    navigateBack: (() -> Unit)?,
    navigate: (Screen) -> Unit,
    onIslandChanged: (Boolean) -> Unit,
    onCardChanged: (Boolean) -> Unit
) {
    val spec = AirPodsSpecs.getSpec(ui.model)
    StyledScaffold(
        title = stringResource(R.string.overlay_settings),
        navigateBack = navigateBack
    ) { top, bottom ->
        Column(
            modifier = Modifier
                .padding(top = top, bottom = bottom)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            if (!spec.isHeadset) {
                key(ui.model) {
                    CasePopupSettings(ui, spec, connected, bluetooth, scanner, onCardChanged)
                }
                StyledList {
                    styledListItem(contentText = stringResource(R.string.customize),
                        onClick = { navigate(Screen.ProxCardCustomize) })
                    styledListItem(contentText = stringResource(R.string.size_and_position),
                        onClick = { navigate(Screen.ProxCardSizeAndPosition) })
                }
            }
            StyledList {
                styledToggle(
                    label = stringResource(R.string.island_popup),
                    description = stringResource(R.string.island_popup_description),
                    checked = ui.island,
                    onCheckedChange = onIslandChanged
                )
                styledListItem(contentText = stringResource(R.string.island_settings),
                    onClick = { navigate(Screen.IslandSettings) })
            }
            if (spec.isHeadset && ui.island) {
                val service by LibrePodsAccessibilityService.instance.collectAsStateWithLifecycle()
                val access = rememberOverlayAccess(service != null)
                if (!access.allowed) OverlayButton(R.string.permission_overlay) { access.request() }
            }
            StyledList(description = stringResource(R.string.overlay_more_settings_description)) {
                styledListItem(contentText = stringResource(R.string.more_settings),
                    onClick = { navigate(Screen.AppSettings) })
            }
        }
    }
}

@Composable
private fun CasePopupSettings(
    ui: OverlayUi, spec: AirPodsSpec, connected: Boolean, bluetooth: Boolean,
    scanner: ScanStatus?, onCardChanged: (Boolean) -> Unit
) {
    // This is a separate window. Never attach a connection action to the sample
    // and never change the session that belongs to a real opening of the case.
    val card = ui.settings.proximityCardSettings
    val settings = remember(ui.settings) {
        ui.settings.copy(proximityCardSettings = card.copy(showConnectButton = false))
    }
    val preview = rememberProximityCardPreview(settings)
    val access = rememberOverlayAccess(preview.usingAccessibility)
    val hint = caseGuidance(ui.card, access.allowed, bluetooth, scanner, ui.paired, card.requireBothBudsInCase, ui.report)
    StyledList {
        styledToggle(
            label = stringResource(R.string.proximity_card),
            description = stringResource(hint ?: R.string.proximity_card_description),
            checked = ui.card,
            onCheckedChange = onCardChanged
        )
    }
    val model = if (ui.model == AirPodsModel.UNKNOWN) stringResource(R.string.headphones) else ui.model.modelTitle()
    val viewport = rememberOverlayViewport()
    PreviewSurface(Modifier.fillMaxWidth().height(232.dp)) {
        CardSample(viewport, viewport.card(settings.proximityCardSettings), spec, ui.batteries, connected, model)
    }
    val title = stringResource(R.string.case_preview, model)
    SideEffect { preview.updateDevice(ui.batteries, connected) }
    OverlayPreviewAction(
        access, preview.showing, R.string.show_prox_card, R.string.hide_prox_card,
        show = { preview.showFor(title, spec, ui.batteries, connected) },
        hide = preview::hide
    )
}
