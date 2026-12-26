package me.kavishdevar.librepods.presentation.overlays

import android.content.Context
import android.content.res.Configuration
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import me.kavishdevar.librepods.data.app.IslandSettings
import me.kavishdevar.librepods.data.app.OverlayBatteryStyle
import me.kavishdevar.librepods.data.app.ProximityCardSettings
import kotlin.math.floor

internal data class IslandMinimum(val expanded: Float, val compact: Float)

/** Account for non-linear font scaling one line at a time. Both window placement
 * and the editor must reserve room for the same text and listening controls. */
internal fun Density.islandMinimum(settings: IslandSettings, supportsListening: Boolean = true): IslandMinimum {
    val material = settings.useMaterialStyle
    val controls = supportsListening && settings.showListeningModeControl
    val title = settings.titleSize
    val subtitle = when {
        material -> (title * 1.1f).sp.toPx()
        title > 15f -> (title * 0.85f).sp.toPx()
        else -> 0f
    }
    val lines = (title * 1.25f).sp.toPx() + subtitle
    val minimumRow = when {
        controls -> 64.dp
        material -> 48.dp
        else -> 32.dp
    }
    val row = maxOf(minimumRow.toPx(), lines + 8.dp.toPx())
    val height = (if (controls) 2 * row + 12.dp.toPx() else row) + (if (material) 28.dp else 20.dp).toPx()
    val compact = when {
        material -> 40.dp
        settings.compactBatteryStyle == OverlayBatteryStyle.CIRCLE_TEXT ||
            settings.compactBatteryStyle == OverlayBatteryStyle.TEXT -> 32.dp
        else -> 24.dp
    }
    return IslandMinimum(height, compact.toPx())
}

internal val IslandSettings.titleSize: Float
    get() = if (useMaterialStyle) (fontSize * 0.8f).coerceIn(13f, 24f) else fontSize.coerceIn(12f, 28f)

/** Saved geometry is in pixels. Constrain only the displayed copy so unfolding or
 * rotating back restores the user's original size and position. */
internal data class OverlayViewport(val width: Int, val height: Int, val density: Float) {
    val maxWidth = if (width >= 600f * density) 400f * density else width.toFloat()

    val cardWidths = minOf(240 * density, maxWidth)..maxWidth
    val cardHeights = minOf(120 * density, height.toFloat())..height.toFloat()

    fun islandWidths(expanded: Boolean) = minOf((if (expanded) 160 else 52) * density, maxWidth)..maxWidth
    fun islandHeights(expanded: Boolean, minimum: IslandMinimum): ClosedFloatingPointRange<Float> {
        val lower = if (expanded) minimum.expanded else minimum.compact
        return minOf(lower, height.toFloat())..height.toFloat()
    }

    private fun Float.within(range: ClosedFloatingPointRange<Float>) =
        if (isFinite()) coerceIn(range) else range.start

    private fun Float.fit(minDp: Int, limit: Float): Float {
        val min = minOf(minDp * density, limit)
        return if (isFinite()) coerceIn(min, limit) else min
    }

    fun island(
        settings: IslandSettings,
        expanded: Boolean,
        minimum: IslandMinimum = Density(density).islandMinimum(settings)
    ): IslandSettings {
        val wide = settings.expandedWidth.within(islandWidths(true))
        val small = settings.compactWidth.within(islandWidths(false))
        val tall = settings.expandedHeight.within(islandHeights(true, minimum))
        val short = settings.compactHeight.within(islandHeights(false, minimum))
        val horizontal = floor((width - if (expanded) wide else small) / 2f)
        val vertical = height - if (expanded) tall else short
        return settings.copy(
            expandedWidth = wide, expandedHeight = tall, compactWidth = small, compactHeight = short,
            offsetX = settings.offsetX.takeIf(Float::isFinite)?.coerceIn(-horizontal, horizontal) ?: 0f,
            offsetY = settings.offsetY.fit(0, vertical)
        )
    }

    fun card(settings: ProximityCardSettings): ProximityCardSettings {
        val cardHeight = settings.height.within(cardHeights)
        return settings.copy(width = settings.width.within(cardWidths), height = cardHeight,
            offsetY = settings.offsetY.fit(0, height - cardHeight))
    }
}

internal fun Configuration.centerCard(card: ProximityCardSettings) = card.centerOnTablet &&
    (screenLayout and Configuration.SCREENLAYOUT_SIZE_MASK) >= Configuration.SCREENLAYOUT_SIZE_XLARGE

internal fun Context.overlayViewport() = resources.displayMetrics.run {
    OverlayViewport(widthPixels.coerceAtLeast(1), heightPixels.coerceAtLeast(1), density.takeIf { it > 0f } ?: 1f)
}

@Composable
internal fun ObserveOverlayViewport(viewport: OverlayViewport, onChanged: () -> Unit) {
    val config = LocalConfiguration.current
    val context = LocalContext.current
    // The composition is sized to the floating view. Recheck the available display
    // on configuration changes, even when this window retained its old dimensions.
    LaunchedEffect(config, context) {
        if (context.overlayViewport() != viewport) onChanged()
    }
}
