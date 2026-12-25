package me.kavishdevar.librepods.presentation.overlays

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import me.kavishdevar.librepods.data.app.IslandSettings
import me.kavishdevar.librepods.data.app.ProximityCardSettings
import kotlin.math.floor

/** Saved geometry is in pixels. Constrain only the displayed copy so unfolding or
 * rotating back restores the user's original size and position. */
internal data class OverlayViewport(val width: Int, val height: Int, val density: Float) {
    private val maxWidth = if (width >= 600f * density) 400f * density else width.toFloat()

    private fun Float.fit(minDp: Int, limit: Float): Float {
        val min = minOf(minDp * density, limit)
        return if (isFinite()) coerceIn(min, limit) else min
    }

    fun island(settings: IslandSettings, expanded: Boolean): IslandSettings {
        val wide = settings.expandedWidth.fit(160, maxWidth)
        val small = settings.compactWidth.fit(52, maxWidth)
        val tall = settings.expandedHeight.fit(48, height.toFloat())
        val short = settings.compactHeight.fit(24, height.toFloat())
        val horizontal = floor((width - if (expanded) wide else small) / 2f)
        val vertical = height - if (expanded) tall else short
        return settings.copy(
            expandedWidth = wide, expandedHeight = tall, compactWidth = small, compactHeight = short,
            offsetX = settings.offsetX.takeIf(Float::isFinite)?.coerceIn(-horizontal, horizontal) ?: 0f,
            offsetY = settings.offsetY.fit(0, vertical)
        )
    }

    fun card(settings: ProximityCardSettings): ProximityCardSettings {
        val cardHeight = settings.height.fit(120, height.toFloat())
        return settings.copy(width = settings.width.fit(240, maxWidth), height = cardHeight,
            offsetY = settings.offsetY.fit(0, height - cardHeight))
    }
}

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
