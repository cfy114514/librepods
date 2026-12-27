package me.kavishdevar.librepods.presentation.overlays

import android.content.Context
import android.content.res.Configuration
import android.hardware.display.DisplayManager
import android.view.Display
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
import kotlin.math.ceil
import kotlin.math.floor

internal data class IslandMinimum(val expanded: Float, val compact: Float, val preferredWidth: Float)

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
    val preferredWidth = (136.dp.toPx() + 8 * title.sp.toPx()).coerceIn(304.dp.toPx(), 380.dp.toPx())
    return IslandMinimum(height, compact.toPx(), preferredWidth)
}

internal val IslandSettings.titleSize: Float
    get() {
        val size = fontSize.takeIf { it.isFinite() } ?: 20f
        return if (useMaterialStyle) (size * 0.8f).coerceIn(13f, 24f) else size.coerceIn(12f, 28f)
    }

/** Saved geometry is in pixels. Constrain only the displayed copy so unfolding or
 * rotating back restores the user's original size and position. */
internal data class OverlayViewport(
    val width: Int,
    val height: Int,
    val density: Float,
    val fontScale: Float = 1f,
    val cutoutTop: Int = 0,
    val cutoutBottom: Int = 0,
    val cutoutSide: Int = 0
) {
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

    // The window is centered with a signed X offset. Use a symmetric safe area
    // so the editor and a floating window have the same travel in landscape.
    private val side get() = cutoutSide.coerceIn(0, (width - 1) / 2)
    private val top get() = cutoutTop.coerceIn(0, height - 1)
    private val room get() = height - top - cutoutBottom.coerceIn(0, height - top - 1)

    fun islandHeightLimit(automatic: Boolean) = if (automatic) room else height

    fun islandTravelX(span: Float, automatic: Boolean): Float =
        (floor((width - span) / 2f) - if (automatic) side else 0).coerceAtLeast(0f)

    fun islandTravelY(span: Float, automatic: Boolean): ClosedFloatingPointRange<Float> {
        val start = if (automatic) top.toFloat() else 0f
        return start..(start + (islandHeightLimit(automatic) - span).coerceAtLeast(0f))
    }

    fun island(
        settings: IslandSettings,
        expanded: Boolean,
        minimum: IslandMinimum = Density(density, fontScale).islandMinimum(settings)
    ): IslandSettings {
        val usable = (width - 2 * side).toFloat()
        val insetWidth = (usable - 24 * density).coerceAtLeast(minOf(160 * density, usable))
        val wide = if (settings.autoSizeExpanded) minOf(insetWidth, minimum.preferredWidth)
            else settings.expandedWidth.within(islandWidths(true))
        val small = if (settings.autoSizeCompact) {
            val desired = if (settings.compactBatteryStyle == OverlayBatteryStyle.NONE) 56 else 104
            minOf(usable, desired * density)
        } else settings.compactWidth.within(islandWidths(false))
        val tall = if (settings.autoSizeExpanded) ceil(maxOf(76 * density, minimum.expanded)).coerceAtMost(room.toFloat())
            else settings.expandedHeight.within(islandHeights(true, minimum))
        val short = if (settings.autoSizeCompact) ceil(maxOf(48 * density, minimum.compact)).coerceAtMost(room.toFloat())
            else settings.compactHeight.within(islandHeights(false, minimum))
        val automatic = settings.autoSize(expanded)
        val horizontal = islandTravelX(if (expanded) wide else small, automatic)
        val vertical = islandTravelY(if (expanded) tall else short, automatic)
        return settings.copy(
            expandedWidth = wide, expandedHeight = tall, compactWidth = small, compactHeight = short,
            offsetX = settings.offsetX.takeIf(Float::isFinite)?.coerceIn(-horizontal, horizontal) ?: 0f,
            offsetY = settings.offsetY.within(vertical)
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

internal fun Context.overlayViewport(): OverlayViewport {
    // Services need not have a visual context. Use the same default display
    // as their WindowManager and only query it on configuration changes.
    val cutout = runCatching {
        if (isUiContext) display.cutout
        else getSystemService(DisplayManager::class.java)?.getDisplay(Display.DEFAULT_DISPLAY)?.cutout
    }.getOrNull()
    val metrics = resources.displayMetrics
    return OverlayViewport(
        metrics.widthPixels.coerceAtLeast(1), metrics.heightPixels.coerceAtLeast(1),
        metrics.density.takeIf { it > 0f && it.isFinite() } ?: 1f,
        resources.configuration.fontScale.takeIf { it > 0f && it.isFinite() } ?: 1f,
        cutout?.safeInsetTop ?: 0, cutout?.safeInsetBottom ?: 0,
        maxOf(cutout?.safeInsetLeft ?: 0, cutout?.safeInsetRight ?: 0)
    )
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
