package me.kavishdevar.librepods.presentation.screens.settings.island

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import me.kavishdevar.librepods.R
import me.kavishdevar.librepods.data.app.IslandSettings
import me.kavishdevar.librepods.data.app.OverlayBatteryStyle
import me.kavishdevar.librepods.presentation.components.primitives.StyledList
import me.kavishdevar.librepods.presentation.components.primitives.StyledToggle
import me.kavishdevar.librepods.presentation.components.primitives.styledListItem
import me.kavishdevar.librepods.presentation.design.LocalAccessibilitySettings
import me.kavishdevar.librepods.presentation.screens.settings.OverlaySlider
import me.kavishdevar.librepods.presentation.screens.settings.OverlayUnit

@Composable
internal fun IslandAppearanceControls(
    settings: IslandSettings,
    expanded: Boolean,
    accessible: Boolean,
    change: IslandEdit
) {
    val material = settings.useMaterialStyle
    val accessibility = LocalAccessibilitySettings.current
    val alpha = if (expanded) settings.expandedBackgroundAlpha else settings.compactBackgroundAlpha
    val monochrome = if (expanded) settings.expandedUseMonochrome else settings.compactUseMonochrome
    val tapOpens = if (expanded) settings.expandedOpenAppOnTap else settings.compactOpenAppOnTap
    val style = if (expanded) settings.expandedBatteryStyle else settings.compactBatteryStyle
    val border = if (expanded) settings.expandedBorderWidth else settings.compactBorderWidth
    val radius = if (expanded) settings.expandedBorderRadius else settings.compactBorderRadius

    OverlaySlider(R.string.opacity, alpha, 0f..1f, OverlayUnit.Percent,
        enabled = !accessibility.reduceTransparency && !accessibility.increaseContrast) { next ->
        change { if (expanded) it.copy(expandedBackgroundAlpha = next) else it.copy(compactBackgroundAlpha = next) }
    }
    StyledList(title = stringResource(R.string.icon)) {
        for (mono in listOf(true, false)) {
            styledListItem(
                contentText = stringResource(if (mono) R.string.monochrome else R.string.image),
                selected = (material || monochrome) == mono,
                enabled = !material,
                onClick = {
                    change { if (expanded) it.copy(expandedUseMonochrome = mono) else it.copy(compactUseMonochrome = mono) }
                }
            )
        }
    }
    if (expanded) {
        StyledToggle(
            label = stringResource(R.string.listening_mode_controls),
            checked = settings.showListeningModeControl,
            onCheckedChange = { value -> change { it.copy(showListeningModeControl = value) } }
        )
    } else {
        IslandAccess(settings, accessible, change)
    }
    val app = stringResource(R.string.app_name)
    StyledList(description = if (!expanded && !tapOpens) stringResource(R.string.tap_to_expand) else null) {
        for (tap in listOf(true, false)) {
            val label = if (tap) R.string.tap_to_open_something else R.string.long_press_to_open_something
            styledListItem(
                contentText = stringResource(label, app),
                selected = tapOpens == tap,
                onClick = {
                    change { if (expanded) it.copy(expandedOpenAppOnTap = tap) else it.copy(compactOpenAppOnTap = tap) }
                }
            )
        }
    }
    StyledList(title = stringResource(R.string.battery_style)) {
        for (option in OverlayBatteryStyle.entries) {
            val label = when (option) {
                OverlayBatteryStyle.NONE -> R.string.don_t_show
                OverlayBatteryStyle.CIRCLE -> R.string.ring
                OverlayBatteryStyle.TEXT -> R.string.text
                OverlayBatteryStyle.CIRCLE_TEXT -> R.string.both
            }
            styledListItem(
                contentText = stringResource(label), selected = option == style,
                onClick = {
                    change { if (expanded) it.copy(expandedBatteryStyle = option) else it.copy(compactBatteryStyle = option) }
                }
            )
        }
    }
    if (expanded) {
        OverlaySlider(R.string.font_size, settings.fontSize, 12f..28f, OverlayUnit.Sp,
            snaps = listOf(12f, 16f, 20f, 24f, 28f)) { next ->
            change { it.copy(fontSize = next) }
        }
    }
    OverlaySlider(R.string.border_width, border, 0f..4f) { next ->
        change { if (expanded) it.copy(expandedBorderWidth = next) else it.copy(compactBorderWidth = next) }
    }
    OverlaySlider(R.string.border_radius, radius, 0f..150f, enabled = !material) { next ->
        change { if (expanded) it.copy(expandedBorderRadius = next) else it.copy(compactBorderRadius = next) }
    }
}
