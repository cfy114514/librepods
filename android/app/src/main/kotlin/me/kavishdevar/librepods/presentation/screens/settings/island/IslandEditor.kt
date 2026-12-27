package me.kavishdevar.librepods.presentation.screens.settings.island

import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Constraints
import me.kavishdevar.librepods.R
import me.kavishdevar.librepods.core.devices.AirPodsModel
import me.kavishdevar.librepods.core.devices.AirPodsSpecs
import me.kavishdevar.librepods.data.app.IslandSettings
import me.kavishdevar.librepods.data.app.withCompactAppearance
import me.kavishdevar.librepods.data.app.withCompactGeometry
import me.kavishdevar.librepods.data.app.withExpandedAppearance
import me.kavishdevar.librepods.data.app.withExpandedGeometry
import me.kavishdevar.librepods.database.app.AppSettingsEntity
import me.kavishdevar.librepods.presentation.components.primitives.rememberPreferenceEdit
import me.kavishdevar.librepods.presentation.overlays.IslandContent
import me.kavishdevar.librepods.presentation.overlays.IslandState
import me.kavishdevar.librepods.presentation.overlays.IslandType
import me.kavishdevar.librepods.presentation.overlays.IslandWindow
import me.kavishdevar.librepods.presentation.overlays.islandMinimum
import me.kavishdevar.librepods.presentation.screens.settings.OverlayEditor
import me.kavishdevar.librepods.presentation.screens.settings.OverlayPreviewAction
import me.kavishdevar.librepods.presentation.screens.settings.OverlaySample
import me.kavishdevar.librepods.presentation.screens.settings.rememberOverlayAccess
import me.kavishdevar.librepods.presentation.screens.settings.rememberOverlayViewport

internal enum class IslandPage(@StringRes val title: Int) {
    Main(R.string.island_settings),
    ExpandedGeometry(R.string.size_and_position), CompactGeometry(R.string.size_and_position),
    ExpandedAppearance(R.string.customize), CompactAppearance(R.string.customize);

    fun expanded(settings: IslandSettings) = when (this) {
        Main -> settings.enableExpanded
        ExpandedGeometry, ExpandedAppearance -> true
        CompactGeometry, CompactAppearance -> false
    }

    fun merge(stored: IslandSettings, edited: IslandSettings) = when (this) {
        Main -> edited
        ExpandedGeometry -> stored.withExpandedGeometry(edited)
        CompactGeometry -> stored.withCompactGeometry(edited)
        ExpandedAppearance -> stored.withExpandedAppearance(edited)
        CompactAppearance -> stored.withCompactAppearance(edited)
    }
}

internal typealias IslandEdit = ((IslandSettings) -> IslandSettings) -> Unit

@Composable
internal fun IslandEditor(
    page: IslandPage,
    settings: AppSettingsEntity,
    preview: IslandWindow,
    navigateBack: (() -> Unit)?,
    navigate: (IslandPage) -> Unit,
    save: (IslandSettings) -> Unit
) {
    val edit = rememberPreferenceEdit(settings.islandSettings, 180L, page, save)
    val change: IslandEdit = { transform -> edit.change(transform(edit.value)) }
    val current = edit.value
    val expanded = page.expanded(current)
    val state = if (expanded) IslandState.EXPANDED else IslandState.COMPACT
    val viewport = rememberOverlayViewport()
    val fitted = viewport.island(current, expanded, LocalDensity.current.islandMinimum(current))
    val model = AirPodsModel.AIRPODS_PRO_3
    val name = AirPodsSpecs.getSpec(model).displayName
    val showing = preview.islandState != IslandState.CLOSE

    if (showing) {
        SideEffect { preview.updateSettings(settings.copy(islandSettings = current)) }
        LaunchedEffect(state) { if (preview.isVisible) preview.changeState(state) }
    }
    OverlayEditor(
        title = page.title,
        navigateBack = navigateBack,
        preview = {
            OverlaySample(Constraints(maxWidth = viewport.width, maxHeight = viewport.height),
                offsetX = fitted.offsetX, offsetY = fitted.offsetY) {
                IslandContent(
                    name = name, model = model, batteryLevel = 72,
                    type = IslandType.CONNECTED, reversed = false, otherDeviceName = null,
                    islandSettings = fitted, islandState = state, sample = true,
                    maxHeightPx = viewport.islandHeightLimit(fitted.autoSize(expanded)),
                    cutoutTopPx = viewport.cutoutTop,
                    showOffListeningMode = true, noiseControlModeValue = 3,
                    onNoiseControlModeChanged = {}, onAdaptiveStrengthChanged = {}
                )
            }
        },
        action = {
            OverlayPreviewAction(
                rememberOverlayAccess(preview.usingAccessibilityService), showing, R.string.show_island, R.string.hide_island,
                show = {
                    edit.flush()
                    preview.updateSettings(settings.copy(islandSettings = edit.value))
                    preview.show(name = name, model = model, batteryLevel = 72, forcedState = state,
                        keepOpen = true, showOffListeningMode = true, noiseControlModeValue = 3)
                    preview.isVisible
                },
                hide = preview::close
            )
        },
        resetLabel = if (page == IslandPage.Main) R.string.reset_island_settings else R.string.reset,
        reset = {
            edit.change(page.merge(edit.value, IslandSettings.adaptive()))
            edit.flush()
        }
    ) {
        val accessible = preview.usingAccessibilityService
        when (page) {
            IslandPage.Main -> IslandDefaults(current, accessible, change) {
                preview.close()
                edit.flush()
                navigate(it)
            }
            IslandPage.CompactGeometry, IslandPage.ExpandedGeometry ->
                IslandGeometryControls(fitted, viewport, expanded, change)
            IslandPage.CompactAppearance, IslandPage.ExpandedAppearance ->
                IslandAppearanceControls(current, expanded, accessible, change)
        }
    }
}
