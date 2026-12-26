package me.kavishdevar.librepods.presentation.screens.settings.proxcard

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import me.kavishdevar.librepods.R
import me.kavishdevar.librepods.data.app.ProximityCardSettings
import me.kavishdevar.librepods.presentation.components.primitives.StyledToggle
import me.kavishdevar.librepods.presentation.design.LocalAccessibilitySettings
import me.kavishdevar.librepods.presentation.screens.settings.OverlaySlider
import me.kavishdevar.librepods.presentation.screens.settings.OverlayUnit
import me.kavishdevar.librepods.presentation.viewmodel.AppSettingsViewModel

@Composable
fun ProximityCardCustomizeRoute(viewModel: AppSettingsViewModel, navigateBack: (() -> Unit)?) {
    CardEditorRoute(viewModel, navigateBack, geometry = false)
}

@Composable
internal fun CardAppearanceControls(card: ProximityCardSettings, change: CardEdit) {
    val accessibility = LocalAccessibilitySettings.current
    StyledToggle(
        label = stringResource(R.string.overlay_material_style),
        description = stringResource(R.string.overlay_material_card),
        checked = card.useMaterialStyle,
        onCheckedChange = { value -> change { it.copy(useMaterialStyle = value) } }
    )
    OverlaySlider(R.string.opacity, card.backgroundAlpha, 0f..1f, OverlayUnit.Percent,
        enabled = !accessibility.reduceTransparency && !accessibility.increaseContrast) { alpha ->
        change { it.copy(backgroundAlpha = alpha) }
    }
    StyledToggle(
        label = stringResource(R.string.show_close_button),
        checked = card.showCloseButton,
        onCheckedChange = { value -> change { it.copy(showCloseButton = value) } }
    )
    StyledToggle(
        label = stringResource(R.string.show_connect_button),
        checked = card.showConnectButton,
        onCheckedChange = { value -> change { it.copy(showConnectButton = value) } }
    )
    StyledToggle(
        label = stringResource(R.string.use_video_loop),
        checked = card.useVideo,
        enabled = !card.useMaterialStyle,
        onCheckedChange = { value -> change { it.copy(useVideo = value) } }
    )
    StyledToggle(
        label = stringResource(R.string.require_both_buds_in_case),
        checked = card.requireBothBudsInCase,
        onCheckedChange = { value -> change { it.copy(requireBothBudsInCase = value) } }
    )
    OverlaySlider(R.string.border_width, card.borderWidth, 0f..4f, OverlayUnit.Dp) { width ->
        change { it.copy(borderWidth = width) }
    }
    OverlaySlider(R.string.border_radius, card.borderRadius, 0f..150f, enabled = !card.useMaterialStyle) { radius ->
        change { it.copy(borderRadius = radius) }
    }
}
