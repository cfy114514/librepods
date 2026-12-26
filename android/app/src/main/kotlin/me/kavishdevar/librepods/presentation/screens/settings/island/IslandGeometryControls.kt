package me.kavishdevar.librepods.presentation.screens.settings.island

import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalDensity
import me.kavishdevar.librepods.R
import me.kavishdevar.librepods.data.app.IslandSettings
import me.kavishdevar.librepods.presentation.overlays.OverlayViewport
import me.kavishdevar.librepods.presentation.overlays.islandMinimum
import me.kavishdevar.librepods.presentation.screens.settings.OverlaySlider
import kotlin.math.floor

@Composable
internal fun IslandGeometryControls(
    fitted: IslandSettings,
    viewport: OverlayViewport,
    expanded: Boolean,
    change: IslandEdit
) {
    val width = if (expanded) fitted.expandedWidth else fitted.compactWidth
    val height = if (expanded) fitted.expandedHeight else fitted.compactHeight
    val widthRange = viewport.islandWidths(expanded)
    val heightRange = viewport.islandHeights(expanded, LocalDensity.current.islandMinimum(fitted))
    val travel = floor((viewport.width - width) / 2f)
    OverlaySlider(R.string.width, width, widthRange) { next ->
        change { if (expanded) it.copy(expandedWidth = next) else it.copy(compactWidth = next) }
    }
    OverlaySlider(R.string.height, height, heightRange) { next ->
        change { if (expanded) it.copy(expandedHeight = next) else it.copy(compactHeight = next) }
    }
    OverlaySlider(R.string.horizontal_offset, fitted.offsetX, -travel..travel, snaps = listOf(0f)) { x ->
        change { it.copy(offsetX = x) }
    }
    OverlaySlider(R.string.vertical_offset, fitted.offsetY, 0f..(viewport.height - height),
        snaps = listOf(IslandSettings().offsetY)) { y ->
        change { it.copy(offsetY = y) }
    }
}
