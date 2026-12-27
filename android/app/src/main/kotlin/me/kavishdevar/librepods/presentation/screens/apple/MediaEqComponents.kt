package me.kavishdevar.librepods.presentation.screens.apple

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import me.kavishdevar.librepods.R
import me.kavishdevar.librepods.media.MediaCurve
import me.kavishdevar.librepods.presentation.components.primitives.StyledList
import me.kavishdevar.librepods.presentation.components.primitives.StyledSlider
import me.kavishdevar.librepods.presentation.components.primitives.styledListItem
import java.text.NumberFormat
import kotlin.math.abs
import kotlin.math.roundToInt

@Composable
internal fun MediaEqEditor(
    curve: MediaCurve,
    enabled: Boolean,
    edit: ((MediaCurve) -> MediaCurve) -> Unit
) {
    var band by rememberSaveable { mutableIntStateOf(2) }
    val locale = LocalConfiguration.current.locales[0]
    val numbers = remember(locale) { NumberFormat.getNumberInstance(locale).apply { maximumFractionDigits = 1 } }
    fun db(steps: Int) = (if (steps < 0) "−" else "") + numbers.format(abs(steps) / 2.0) + " dB"
    val left = stringResource(R.string.left)
    val right = stringResource(R.string.right)
    val frequency = MediaCurve.centers[band]
    val sides = listOf(left, right)
    val afterBalance = sides.mapIndexed { side, name ->
        "$name  ${db((curve.gain(side, band) * 2).roundToInt())}"
    }
    CurveCard(curve, band, afterBalance) { band = it }

    for ((side, name) in sides.withIndex()) {
        val slot = side * 8 + band
        val value = curve.level(slot)
        Level(
            stringResource(R.string.att_eq_side, name, frequency), value, db(value),
            -MediaCurve.MAX_CUT..0, enabled
        ) { next -> edit { it.setLevel(slot, next) } }
    }
    val shift = curve.balance
    val toward = if (shift < 0) left else right
    Level(
        stringResource(R.string.balance), shift,
        if (shift == 0) db(0) else "$toward  ${db(abs(shift))}",
        -MediaCurve.MAX_BALANCE..MediaCurve.MAX_BALANCE, enabled, left, right
    ) { next -> edit { it.setBalance(next) } }
    if (curve.imported) {
        Level(
            stringResource(R.string.media_eq_strength), curve.strength, db(curve.strength),
            0..MediaCurve.MAX_CUT, enabled
        ) { next -> edit { it.setStrength(next) } }
    }
    val matching = MediaCurve.centers.indices.all { curve.level(it) == curve.level(it + 8) }
    StyledList {
        styledListItem(contentText = stringResource(R.string.media_eq_center), enabled = enabled && shift != 0,
            onClick = { edit { it.setBalance(0) } })
        styledListItem(contentText = stringResource(R.string.media_eq_match_left), enabled = enabled && !matching,
            onClick = { edit { it.copyLevels(0) } })
        styledListItem(contentText = stringResource(R.string.media_eq_match_right), enabled = enabled && !matching,
            onClick = { edit { it.copyLevels(1) } })
        styledListItem(contentText = stringResource(R.string.media_eq_reset), enabled = enabled && curve.hasEdits,
            onClick = { edit { it.reset() } })
        if (curve.imported) styledListItem(
            contentText = stringResource(R.string.media_eq_flat_action),
            enabled = enabled,
            onClick = { edit { MediaCurve.flat } }
        )
    }
}

@Composable
private fun Level(
    label: String,
    steps: Int,
    description: String,
    range: IntRange,
    enabled: Boolean,
    left: String? = null,
    right: String? = null,
    change: (Int) -> Unit
) {
    StyledSlider(
        label = label,
        value = steps / 2f,
        onValueChange = { value -> if (enabled && value.isFinite()) change((value * 2).roundToInt()) },
        valueRange = range.first / 2f..range.last / 2f,
        startLabel = left,
        endLabel = right,
        snapPoints = if (left != null) listOf(0f) else emptyList(),
        snapThreshold = 0.45f,
        independent = true,
        description = description,
        progressDescription = description,
        enabled = enabled
    )
}

@Composable
private fun CurveCard(curve: MediaCurve, band: Int, values: List<String>, select: (Int) -> Unit) {
    val colors = MaterialTheme.colorScheme
    val type = MaterialTheme.typography
    val hz = stringResource(R.string.att_frequency, MediaCurve.centers[band])
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(colors.surfaceContainerHigh).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text(stringResource(R.string.media_eq_preview) + " · " + hz,
            style = type.titleMedium, color = colors.onSurface)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(20.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            for ((side, text) in values.withIndex()) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Canvas(Modifier.size(12.dp)) {
                        if (side == 0) drawCircle(colors.primary, radius = 5.dp.toPx())
                        else drawCircle(colors.tertiary, radius = 5.dp.toPx(), style = Stroke(2.dp.toPx()))
                    }
                    Text(text, style = type.labelLarge, color = colors.onSurface)
                }
            }
        }
        Plot(curve, band, select)
        Text(stringResource(R.string.media_eq_band), style = type.bodySmall, color = colors.onSurfaceVariant)
        BandPicker(band, select)
    }
}

@Composable
private fun Plot(curve: MediaCurve, band: Int, select: (Int) -> Unit) {
    val colors = MaterialTheme.colorScheme
    val bands = MediaCurve.centers.indices
    val floor = when {
        abs(curve.balance) > 20 -> 30
        curve.balance != 0 -> 20
        else -> 10
    }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.heightIn(min = 124.dp).padding(end = 6.dp), verticalArrangement = Arrangement.SpaceBetween) {
            for (db in listOf(0, -floor / 2, -floor)) {
                Text(db.toString(), style = MaterialTheme.typography.labelSmall,
                    color = colors.onSurfaceVariant, modifier = Modifier.clearAndSetSemantics {})
            }
        }
        Canvas(Modifier.weight(1f).height(124.dp).pointerInput(select) {
            detectTapGestures { p -> if (size.width > 0) select(((p.x / size.width) * 8).toInt().coerceIn(0, 7)) }
        }) {
            val step = size.width / 8
            val pad = 10.dp.toPx()
            val height = size.height - 2 * pad
            val stripe = colors.primary.copy(alpha = 0.10f)
            drawRoundRect(stripe, Offset(step * band, 0f), Size(step, size.height),
                androidx.compose.ui.geometry.CornerRadius(8.dp.toPx()))
            for (i in 0..4) {
                val y = pad + height * i / 4
                val alpha = if (i % 2 == 0) 0.38f else 0.18f
                drawLine(colors.outline.copy(alpha), Offset(0f, y), Offset(size.width, y), 1.dp.toPx())
            }
            for (side in 0..1) {
                val ink = if (side == 0) colors.primary else colors.tertiary
                val dash = if (side == 0) null else PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 4.dp.toPx()))
                fun point(i: Int) = Offset(step * (i + 0.5f), pad - height * curve.gain(side, i) / floor)
                for (i in 1..bands.last) {
                    drawLine(ink, point(i - 1), point(i), 2.dp.toPx(), StrokeCap.Round, dash)
                }
                for (i in bands) {
                    val center = point(i)
                    val extra = if (i == band) 1.5.dp.toPx() else 0f
                    if (side == 0) drawCircle(ink, 3.dp.toPx() + extra, center)
                    else drawCircle(ink, 5.5.dp.toPx() + extra, center, style = Stroke(2.dp.toPx()))
                }
            }
        }
    }
}

@Composable
private fun BandPicker(band: Int, select: (Int) -> Unit) {
    val minimum = maxOf(48.dp, with(LocalDensity.current) { 44.sp.toDp() } + 4.dp)
    val colors = MaterialTheme.colorScheme
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val across = listOf(8, 4, 2, 1).first { it == 1 || maxWidth >= minimum * it }
        Column(Modifier.selectableGroup()) {
            for (group in MediaCurve.centers.indices.chunked(across)) {
                Row {
                    for (i in group) {
                        val selected = band == i
                        val hz = MediaCurve.centers[i]
                        val frequency = stringResource(R.string.att_frequency, hz)
                        Box(
                            Modifier.weight(1f).heightIn(min = 48.dp)
                                .clip(RoundedCornerShape(16.dp))
                                .background(if (selected) colors.primary else Color.Transparent)
                                .selectable(selected, role = Role.RadioButton, onClick = { select(i) })
                                .semantics { contentDescription = frequency },
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                if (hz < 1000) hz.toString() else "${hz / 1000}k",
                                modifier = Modifier.clearAndSetSemantics {},
                                color = if (selected) colors.onPrimary else colors.onSurface,
                                style = MaterialTheme.typography.labelLarge
                            )
                        }
                    }
                }
            }
        }
    }
}
