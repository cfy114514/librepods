package me.kavishdevar.librepods.presentation.screens.apple

import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLocale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.hideFromAccessibility
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt
import me.kavishdevar.librepods.R
import me.kavishdevar.librepods.core.bluetooth.aacp.types.CustomEq

private val travel = 200.dp
private val target = 48.dp
private val onDark = listOf(
    Color(0xFFFFA300), Color(0xFFFCE600), Color(0xFF00FAAF), Color(0xFF00FAFF), Color(0xFF00B5FF)
)
private val onLight = listOf(
    Color(0xFFBF5000), Color(0xFF927000), Color(0xFF00845F), Color(0xFF007E99), Color(0xFF0060D0)
)

@Composable
internal fun EqualizerCard(edit: EqualizerEdit, enabled: Boolean, saved: CustomEq? = null) {
    val surface = MaterialTheme.colorScheme.surfaceContainerHigh
    val colors = if (surface.luminance() < .35f) onDark else onLight
    val guide = MaterialTheme.colorScheme.onSurface.copy(alpha = .25f)
    val labels = listOf(
        stringResource(R.string.eq_low), stringResource(R.string.eq_mid), stringResource(R.string.eq_high)
    )
    Column(
        Modifier.fillMaxWidth().background(surface, RoundedCornerShape(28.dp))
            .padding(horizontal = 16.dp).padding(top = 8.dp, bottom = 20.dp)
    ) {
        Row(
            Modifier.fillMaxWidth().height(travel + target).curve(edit, colors, guide, saved),
            verticalAlignment = Alignment.CenterVertically
        ) {
            // Changing devices during a drag must cancel the old pointer stream.
            key(edit) {
                for (band in EqBand.entries) {
                    Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                        BandThumb(edit, band, labels[band.ordinal], enabled, colors, surface)
                    }
                }
            }
        }
        Row(Modifier.fillMaxWidth().semantics { hideFromAccessibility() }) {
            for (band in EqBand.entries) {
                Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        labels[band.ordinal],
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center
                    )
                    LevelText(band, edit)
                }
            }
        }
    }
}

@Composable
private fun LevelText(band: EqBand, edit: EqualizerEdit) {
    val level = band.read(edit.value)
    val locale = LocalLocale.current.platformLocale
    Text(
        text = remember(level, locale) { "%d".format(locale, level) },
        style = MaterialTheme.typography.titleMedium,
        color = MaterialTheme.colorScheme.onSurface
    )
}

private fun Modifier.curve(edit: EqualizerEdit, colors: List<Color>, guide: Color, saved: CustomEq?) = drawWithCache {
    val top = target.toPx() / 2
    val bottom = size.height - top
    val unit = (bottom - top) / 100
    val dx = size.width / 6
    val rtl = layoutDirection == LayoutDirection.Rtl
    val gradient = Brush.verticalGradient(colors, startY = top, endY = bottom)
    val dashes = PathEffect.dashPathEffect(floatArrayOf(5.dp.toPx(), 5.dp.toPx()))
    val path = Path()
    val stroke = Stroke(width = 3.dp.toPx(), cap = StrokeCap.Round)
    val reference = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round, pathEffect = dashes)
    fun trace(eq: CustomEq) {
        val left = bottom - unit * (if (rtl) eq.high else eq.low)
        val middle = bottom - unit * eq.mid
        val right = bottom - unit * (if (rtl) eq.low else eq.high)
        path.reset()
        path.moveTo(0f, left)
        path.lineTo(dx, left)
        path.cubicTo(2 * dx, left, 2 * dx, middle, 3 * dx, middle)
        path.cubicTo(4 * dx, middle, 4 * dx, right, 5 * dx, right)
        path.lineTo(size.width, right)
    }
    onDrawBehind {
        for (i in 0..2) {
            val x = (1 + 2 * i) * dx
            drawLine(guide, Offset(x, top), Offset(x, bottom), 1.dp.toPx(), pathEffect = dashes)
        }
        drawLine(guide, Offset(0f, center.y), Offset(size.width, center.y), 1.dp.toPx())
        val eq = edit.value
        if (saved != null && saved != eq) {
            trace(saved)
            drawPath(path, guide.copy(alpha = 0.6f), style = reference)
        }
        trace(eq)
        drawPath(path, gradient, style = stroke)
    }
}

private class DragPosition(var level: Float = 0f)

@Composable
private fun BandThumb(
    edit: EqualizerEdit,
    band: EqBand,
    label: String,
    enabled: Boolean,
    colors: List<Color>,
    surface: Color
) {
    val pixels = with(LocalDensity.current) { travel.toPx() / 100f }
    val drag = remember { DragPosition() }
    val interaction = remember { MutableInteractionSource() }
    val dragging by interaction.collectIsDraggedAsState()
    val focused by interaction.collectIsFocusedAsState()
    val state = rememberDraggableState { delta ->
        drag.level = (drag.level - delta / pixels).coerceIn(0f, 100f)
        edit.change(band, drag.level)
    }
    Box(
        Modifier.size(target)
            .offset { IntOffset(0, ((50 - band.read(edit.value)) * pixels).roundToInt()) }
            .semantics {
                val level = band.read(edit.value)
                contentDescription = label
                progressBarRangeInfo = ProgressBarRangeInfo(level.toFloat(), 0f..100f, steps = 99)
                stateDescription = level.toString()
                if (enabled) setProgress { edit.change(band, it) } else disabled()
            }
            .onKeyEvent { event ->
                if (!enabled || event.type != KeyEventType.KeyDown) return@onKeyEvent false
                val level = band.read(edit.value)
                val next = when (event.key) {
                    Key.DirectionUp -> level + 1
                    Key.DirectionDown -> level - 1
                    Key.MoveHome -> 0
                    Key.MoveEnd -> 100
                    else -> return@onKeyEvent false
                }
                edit.change(band, next.toFloat())
                true
            }
            .focusable(enabled, interaction)
            .draggable(
                state = state,
                orientation = Orientation.Vertical,
                enabled = enabled,
                interactionSource = interaction,
                onDragStarted = { drag.level = band.read(edit.value).toFloat() }
            )
            .drawBehind {
                val position = (100 - band.read(edit.value)) * colors.lastIndex / 100f
                val lower = position.toInt().coerceAtMost(colors.lastIndex - 1)
                val color = lerp(colors[lower], colors[lower + 1], position - lower)
                if (dragging || focused) drawCircle(color.copy(alpha = .22f), 22.dp.toPx())
                drawCircle(surface, 13.dp.toPx())
                drawCircle(color, 10.dp.toPx())
                drawCircle(surface, 4.dp.toPx())
            }
    )
}
