package me.kavishdevar.librepods.presentation.screens.settings

import android.content.Context
import android.content.Intent
import android.provider.Settings
import android.widget.Toast
import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.PointMode
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import me.kavishdevar.librepods.R
import me.kavishdevar.librepods.presentation.components.primitives.MaterialButtonStyle
import me.kavishdevar.librepods.presentation.components.primitives.StyledButton
import me.kavishdevar.librepods.presentation.components.primitives.StyledScaffold
import me.kavishdevar.librepods.presentation.components.primitives.StyledSlider
import me.kavishdevar.librepods.presentation.overlays.OverlayViewport
import me.kavishdevar.librepods.presentation.overlays.overlayViewport
import java.text.NumberFormat
import kotlin.math.roundToInt

@Composable
internal fun rememberOverlayViewport(): OverlayViewport {
    val context = LocalContext.current
    return remember(context, LocalConfiguration.current) { context.overlayViewport() }
}

internal class OverlayAccess(private val context: Context, private val usingAccessibility: Boolean) {
    var allowed by mutableStateOf(canShow())
        private set

    private fun canShow() = usingAccessibility || Settings.canDrawOverlays(context)

    fun refresh() {
        allowed = canShow()
    }

    /** Permission may change between composition and the tap. */
    fun request(): Boolean {
        refresh()
        if (allowed) return true
        try {
            context.startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, "package:${context.packageName}".toUri()))
        } catch (_: RuntimeException) {
            Toast.makeText(context, R.string.permission_overlay_unavailable, Toast.LENGTH_LONG).show()
        }
        return false
    }
}

@Composable
internal fun rememberOverlayAccess(usingAccessibility: Boolean): OverlayAccess {
    val context = LocalContext.current
    val access = remember(context, usingAccessibility) { OverlayAccess(context, usingAccessibility) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { access.refresh() }
    return access
}

@Composable
internal fun OverlayButton(@StringRes label: Int, onClick: () -> Unit) {
    StyledButton(
        modifier = Modifier.fillMaxWidth(),
        onClick = onClick,
        materialButtonStyle = MaterialButtonStyle.Outlined
    ) {
        Text(stringResource(label), textAlign = TextAlign.Center)
    }
}

/** The in-page sample works without any system permission. Only the explicit
 * full-size action can open system settings or display a floating window. */
@Composable
internal fun OverlayPreviewAction(
    access: OverlayAccess,
    showing: Boolean,
    @StringRes showLabel: Int,
    @StringRes hideLabel: Int,
    show: () -> Boolean,
    hide: () -> Unit
) {
    val context = LocalContext.current
    val label = when {
        showing -> hideLabel
        access.allowed -> showLabel
        else -> R.string.permission_overlay
    }
    OverlayButton(label) {
        if (showing) {
            hide()
        } else if (access.request() && !show()) {
            Toast.makeText(context, R.string.overlay_preview_failed, Toast.LENGTH_LONG).show()
        }
    }
}

internal enum class OverlayUnit { Pixels, Dp, Sp, Percent }

@Composable
internal fun OverlaySlider(
    @StringRes label: Int,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    unit: OverlayUnit = OverlayUnit.Pixels,
    enabled: Boolean = true,
    snaps: List<Float> = emptyList(),
    change: (Float) -> Unit
) {
    val density = LocalDensity.current.density
    val locale = LocalConfiguration.current.locales[0]
    val formatter = remember(locale, unit) {
        if (unit == OverlayUnit.Percent) NumberFormat.getPercentInstance(locale)
        else NumberFormat.getNumberInstance(locale).apply { maximumFractionDigits = 1 }
    }
    val fixed = range.endInclusive <= range.start
    val display = value.takeIf(Float::isFinite)?.coerceIn(range) ?: range.start
    val amount = when (unit) {
        OverlayUnit.Pixels -> formatter.format(display / density) + " dp"
        OverlayUnit.Dp -> formatter.format(display) + " dp"
        OverlayUnit.Sp -> formatter.format(display) + " sp"
        OverlayUnit.Percent -> formatter.format(display)
    }
    StyledSlider(
        label = stringResource(label) + "  ·  " + amount,
        value = display,
        onValueChange = change,
        valueRange = if (fixed) range.start..(range.start + 1f) else range,
        enabled = enabled && !fixed,
        independent = true,
        snapPoints = snaps.filter { it in range }
    )
}

@Composable
internal fun OverlayEditor(
    @StringRes title: Int,
    navigateBack: (() -> Unit)?,
    preview: @Composable () -> Unit,
    action: @Composable () -> Unit,
    reset: () -> Unit,
    @StringRes resetLabel: Int = R.string.reset,
    controls: @Composable () -> Unit
) {
    val scroll = rememberScrollState()
    StyledScaffold(title = stringResource(title), navigateBack = navigateBack) { top, bottom ->
        BoxWithConstraints(Modifier.fillMaxSize().padding(horizontal = 16.dp).padding(top = top, bottom = bottom)) {
            val split = maxWidth >= 560.dp && (maxWidth > maxHeight || maxWidth >= 820.dp)
            val sticky = maxHeight >= 460.dp && LocalDensity.current.fontScale < 1.7f
            val height = (maxHeight * 0.33f).coerceIn(144.dp, 268.dp)
            val panel = @Composable { modifier: Modifier ->
                Column(
                    modifier.verticalScroll(scroll).padding(vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    if (!split && !sticky) PreviewSurface(Modifier.fillMaxWidth().height(height), preview)
                    action()
                    controls()
                    StyledButton(
                        modifier = Modifier.fillMaxWidth(),
                        onClick = reset,
                        materialButtonStyle = MaterialButtonStyle.Outlined
                    ) {
                        Text(stringResource(resetLabel), textAlign = TextAlign.Center)
                    }
                }
            }
            if (split) {
                Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    PreviewSurface(Modifier.weight(0.9f).fillMaxHeight().padding(vertical = 12.dp), preview)
                    panel(Modifier.weight(1.1f))
                }
            } else {
                Column {
                    if (sticky) PreviewSurface(Modifier.fillMaxWidth().height(height).padding(top = 8.dp), preview)
                    panel(Modifier.weight(1f).fillMaxWidth())
                }
            }
        }
    }
}

@Composable
internal fun PreviewSurface(modifier: Modifier, preview: @Composable () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val tint = colors.primary.copy(alpha = 0.12f).compositeOver(colors.background)
    Column(modifier.clip(RoundedCornerShape(24.dp)).background(tint)) {
        Text(
            stringResource(R.string.overlay_sample),
            modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 10.dp),
            style = MaterialTheme.typography.labelMedium,
            color = colors.onBackground
        )
        val ink = colors.onBackground.copy(alpha = 0.14f)
        Box(
            Modifier.weight(1f).fillMaxWidth().clip(RoundedCornerShape(16.dp))
                .drawWithCache {
                    val points = ArrayList<Offset>()
                    val step = 18.dp.toPx()
                    var x = size.width / 2 % step
                    while (x < size.width) {
                        var y = size.height / 2 % step
                        while (y < size.height) {
                            points.add(Offset(x, y))
                            y += step
                        }
                        x += step
                    }
                    val diameter = 1.75.dp.toPx()
                    onDrawBehind { drawPoints(points, PointMode.Points, ink, diameter, StrokeCap.Round) }
                }
                .clearAndSetSemantics {}
        ) {
            preview()
            // Hit-test this layer instead of the sample controls. Leave the event
            // unconsumed so the surrounding editor can still scroll.
            Box(Modifier.matchParentSize().pointerInput(Unit) {
                awaitPointerEventScope { while (true) awaitPointerEvent() }
            })
        }
    }
}

/** Measure the same content at the real window size, then fit the resulting
 * layer into the preview. Preserve the aspect ratio and physical X direction. */
@Composable
internal fun OverlaySample(
    window: Constraints,
    offsetX: Float = 0f,
    offsetY: Float = 0f,
    content: @Composable () -> Unit
) {
    Layout(modifier = Modifier.fillMaxSize().padding(6.dp), content = content) { children, bounds ->
        val child = children.single().measure(window)
        val width = bounds.maxWidth
        val height = bounds.maxHeight
        val scale = minOf(1f, width / (child.width + 2 * kotlin.math.abs(offsetX)).coerceAtLeast(1f),
            height / (child.height + kotlin.math.abs(offsetY)).coerceAtLeast(1f))
        val x = (width - child.width * scale) / 2 + offsetX * scale
        val y = (height - child.height * scale + offsetY * scale) / 2
        layout(width, height) {
            child.placeWithLayer(x.roundToInt(), y.roundToInt()) {
                transformOrigin = TransformOrigin(0f, 0f)
                scaleX = scale
                scaleY = scale
            }
        }
    }
}
