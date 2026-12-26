package me.kavishdevar.librepods.presentation.screens.settings.proxcard

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import me.kavishdevar.librepods.R
import me.kavishdevar.librepods.data.app.ProximityCardSettings
import me.kavishdevar.librepods.presentation.components.primitives.StyledToggle
import me.kavishdevar.librepods.presentation.overlays.OverlayViewport
import me.kavishdevar.librepods.presentation.screens.settings.OverlaySlider
import me.kavishdevar.librepods.presentation.viewmodel.AppSettingsViewModel

@Composable
fun ProximityCardSizeAndPositionRoute(viewModel: AppSettingsViewModel, navigateBack: (() -> Unit)?) {
    CardEditorRoute(viewModel, navigateBack, geometry = true)
}

@Composable
internal fun CardGeometryControls(
    card: ProximityCardSettings,
    viewport: OverlayViewport,
    centered: Boolean,
    change: CardEdit
) {
    OverlaySlider(R.string.width, card.width, viewport.cardWidths) { width ->
        change { it.copy(width = width) }
    }
    OverlaySlider(R.string.height, card.height, viewport.cardHeights) { size ->
        change { it.copy(height = size) }
    }
    OverlaySlider(R.string.vertical_offset, card.offsetY, 0f..(viewport.height - card.height), enabled = !centered) { offset ->
        change { it.copy(offsetY = offset) }
    }
    StyledToggle(
        label = stringResource(R.string.overlay_center_on_tablet),
        checked = card.centerOnTablet,
        onCheckedChange = { value -> change { it.copy(centerOnTablet = value) } }
    )
}
