package me.kavishdevar.librepods.presentation.screens.settings.proxcard

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.unit.Constraints
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import me.kavishdevar.librepods.R
import me.kavishdevar.librepods.core.devices.AirPodsSpec
import me.kavishdevar.librepods.core.devices.Battery
import me.kavishdevar.librepods.data.app.ProximityCardSettings
import me.kavishdevar.librepods.data.app.withCardAppearance
import me.kavishdevar.librepods.data.app.withCardGeometry
import me.kavishdevar.librepods.presentation.components.primitives.rememberPreferenceEdit
import me.kavishdevar.librepods.presentation.overlays.OverlayViewport
import me.kavishdevar.librepods.presentation.overlays.ProximityCardContent
import me.kavishdevar.librepods.presentation.overlays.ProximityCardState
import me.kavishdevar.librepods.presentation.overlays.centerCard
import me.kavishdevar.librepods.presentation.screens.settings.OverlayEditor
import me.kavishdevar.librepods.presentation.screens.settings.OverlayPreviewAction
import me.kavishdevar.librepods.presentation.screens.settings.OverlaySample
import me.kavishdevar.librepods.presentation.screens.settings.rememberOverlayAccess
import me.kavishdevar.librepods.presentation.screens.settings.rememberOverlayViewport
import me.kavishdevar.librepods.presentation.viewmodel.AppSettingsViewModel

internal fun ProximityCardSettings.applyPage(source: ProximityCardSettings, geometry: Boolean) =
    if (geometry) withCardGeometry(source) else withCardAppearance(source)

@Composable
internal fun CardEditorRoute(viewModel: AppSettingsViewModel, navigateBack: (() -> Unit)?, geometry: Boolean) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    CardEditor(state.settings.proximityCardSettings, geometry, rememberProximityCardPreview(state.settings), navigateBack) { next ->
        viewModel.updateSettings { it.copy(proximityCardSettings = it.proximityCardSettings.applyPage(next, geometry)) }
    }
}

@Composable
internal fun CardEditor(
    stored: ProximityCardSettings,
    geometry: Boolean,
    preview: ProximityCardPreview,
    navigateBack: (() -> Unit)?,
    save: (ProximityCardSettings) -> Unit
) {
    val edit = rememberPreferenceEdit(stored, 180L, geometry, save)
    val viewport = rememberOverlayViewport()
    val card = viewport.card(edit.value)
    val centered = LocalConfiguration.current.centerCard(card)
    OverlayEditor(
        title = if (geometry) R.string.size_and_position else R.string.customize,
        navigateBack = navigateBack,
        preview = { CardSample(viewport, card) },
        action = {
            OverlayPreviewAction(
                rememberOverlayAccess(preview.usingAccessibility), preview.showing, R.string.show_prox_card, R.string.hide_prox_card,
                show = {
                    edit.flush()
                    preview.show()
                },
                hide = preview::hide
            )
        },
        reset = {
            edit.change(edit.value.applyPage(ProximityCardSettings(), geometry))
            edit.flush()
        }
    ) {
        if (geometry) {
            CardGeometryControls(card, viewport, centered) { transform -> edit.change(transform(edit.value)) }
        } else {
            CardAppearanceControls(card) { transform -> edit.change(transform(edit.value)) }
        }
    }
}

@Composable
internal fun CardSample(
    viewport: OverlayViewport,
    card: ProximityCardSettings,
    spec: AirPodsSpec = ProximityCardPreview.spec,
    batteries: Set<Battery> = ProximityCardPreview.levels,
    connected: Boolean = false,
    name: String = spec.displayName
) {
    val centered = LocalConfiguration.current.centerCard(card)
    val offset = if (centered) 0f else card.offsetY
    val width = card.width.toInt()
    val window = if (card.useMaterialStyle) {
        Constraints(minWidth = width, maxWidth = width, maxHeight = (viewport.height - offset).toInt())
    } else {
        Constraints.fixed(width, card.height.toInt())
    }
    OverlaySample(window, offsetY = -offset) {
        ProximityCardContent(
            name = name,
            batteries = batteries,
            settings = card.copy(useVideo = false),
            cardState = ProximityCardState.VISIBLE,
            onConnect = {}, onClosed = {},
            spec = spec,
            airPodsConnected = connected
        )
    }
}

internal typealias CardEdit = ((ProximityCardSettings) -> ProximityCardSettings) -> Unit
