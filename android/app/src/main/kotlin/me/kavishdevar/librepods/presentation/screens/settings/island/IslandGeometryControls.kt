package me.kavishdevar.librepods.presentation.screens.settings.island

import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import me.kavishdevar.librepods.R
import me.kavishdevar.librepods.data.app.IslandSettings
import me.kavishdevar.librepods.presentation.components.primitives.StyledToggle
import me.kavishdevar.librepods.presentation.overlays.OverlayViewport
import me.kavishdevar.librepods.presentation.overlays.islandMinimum
import me.kavishdevar.librepods.presentation.screens.settings.OverlaySlider

@Composable
internal fun IslandGeometryControls(
    fitted: IslandSettings,
    viewport: OverlayViewport,
    expanded: Boolean,
    change: IslandEdit
) {
    val width = if (expanded) fitted.expandedWidth else fitted.compactWidth
    val height = if (expanded) fitted.expandedHeight else fitted.compactHeight
    val automatic = fitted.autoSize(expanded)
    StyledToggle(
        label = stringResource(R.string.island_auto_size),
        description = stringResource(R.string.island_auto_size_description),
        checked = automatic,
        onCheckedChange = { enabled ->
            change { if (expanded) it.copy(autoSizeExpanded = enabled) else it.copy(autoSizeCompact = enabled) }
        }
    )
    if (!automatic) {
        val widthRange = viewport.islandWidths(expanded)
        val heightRange = viewport.islandHeights(expanded, LocalDensity.current.islandMinimum(fitted))
        OverlaySlider(R.string.width, width, widthRange) { next ->
            change { if (expanded) it.copy(expandedWidth = next) else it.copy(compactWidth = next) }
        }
        OverlaySlider(R.string.height, height, heightRange) { next ->
            change { if (expanded) it.copy(expandedHeight = next) else it.copy(compactHeight = next) }
        }
    }
    val travel = viewport.islandTravelX(width, automatic)
    OverlaySlider(R.string.horizontal_offset, fitted.offsetX, -travel..travel, snaps = listOf(0f)) { x ->
        change { it.copy(offsetX = x) }
    }
    OverlaySlider(R.string.vertical_offset, fitted.offsetY, viewport.islandTravelY(height, automatic),
        snaps = listOf(IslandSettings().offsetY)) { y ->
        change { it.copy(offsetY = y) }
    }
}
