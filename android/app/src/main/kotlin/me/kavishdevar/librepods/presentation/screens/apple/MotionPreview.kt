package me.kavishdevar.librepods.presentation.screens.apple

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import me.kavishdevar.librepods.R
import me.kavishdevar.librepods.core.utils.HeadTracking
import me.kavishdevar.librepods.data.app.DesignSystem
import me.kavishdevar.librepods.presentation.design.LocalDesign
import me.kavishdevar.librepods.presentation.design.sectionHeader

@Composable
internal fun PitchYawRatePlot(tracker: HeadTracking) {
    val history = remember(tracker) { MotionHistory() }
    LaunchedEffect(tracker) { tracker.motionReport.collect(history::accept) }
    val material = LocalDesign.current.system == DesignSystem.Material
    val colors = MaterialTheme.colorScheme
    Text(
        text = stringResource(R.string.angular_velocity),
        color = if (material) colors.primary else colors.sectionHeader,
        style = MaterialTheme.typography.labelMediumEmphasized,
        modifier = Modifier.padding(horizontal = 16.dp).padding(top = 4.dp, bottom = if (material) 12.dp else 4.dp)
    )
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = colors.surfaceContainerHigh),
        shape = RoundedCornerShape(if (material) 16.dp else 28.dp)
    ) {
        Column(Modifier.fillMaxWidth().padding(16.dp)) {
            RateLegend(history)
            Spacer(Modifier.height(12.dp))
            RateChart(history, colors.tertiary, colors.primary, colors.onSurface)
        }
    }
}

private data class Reading(val pitch: Float, val yaw: Float, val limit: Float)

@Composable
private fun RateLegend(history: MotionHistory) {
    // The paths can move every frame. Rate-limit formatting and layout, including at 100 Hz.
    var reading by remember(history) { mutableStateOf(Reading(0f, 0f, 3.5f)) }
    LaunchedEffect(history) {
        snapshotFlow { history.revision }.collect {
            val i = history.size - 1
            reading = if (i < 0) Reading(0f, 0f, history.limit)
                else Reading(history.pitchAt(i), history.yawAt(i), history.limit)
            delay(150)
        }
    }
    val colors = MaterialTheme.colorScheme
    FlowRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        LegendDot(colors.tertiary, stringResource(R.string.motion_pitch, reading.pitch), square = false)
        LegendDot(colors.primary, stringResource(R.string.motion_yaw, reading.yaw), square = true)
        Text(
            text = String.format(LocalConfiguration.current.locales[0], "±%.1f", reading.limit),
            style = MaterialTheme.typography.labelSmall,
            color = colors.onSurfaceVariant
        )
    }
}

@Composable
private fun LegendDot(color: Color, label: String, square: Boolean) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Canvas(Modifier.size(8.dp)) { if (square) drawRect(color) else drawCircle(color) }
        Text(text = label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurface)
    }
}

@Composable
private fun RateChart(history: MotionHistory, pitchColor: Color, yawColor: Color, foreground: Color) {
    Spacer(
        Modifier.fillMaxWidth().height(164.dp).testTag("MotionChart").drawWithCache {
            val last = size.width - 4.dp.toPx()
            val zero = size.height / 2
            val xScale = (last - 4.dp.toPx()).coerceAtLeast(0f) / (MotionHistory.CAPACITY - 1)
            val amplitude = size.height * .45f
            val grid = foreground.copy(alpha = .10f)
            val threshold = foreground.copy(alpha = .25f)
            val dash = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 4.dp.toPx()))
            val stroke = Stroke(2.2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
            val yawPath = Path()
            val pitchPath = Path()
            onDrawBehind {
                if (history.revision == 0L) return@onDrawBehind
                val scale = amplitude / history.limit
                for (i in -2..2) {
                    val y = zero + i * amplitude / 2
                    drawLine(if (i == 0) threshold else grid, Offset(0f, y), Offset(size.width, y), 1.dp.toPx())
                }
                for (sign in -1..1 step 2) {
                    val y = zero + sign * .85f * scale
                    drawLine(threshold, Offset(0f, y), Offset(size.width, y), 1.dp.toPx(), pathEffect = dash)
                }

                val count = history.size
                if (count == 0) return@onDrawBehind
                yawPath.reset()
                pitchPath.reset()
                for (i in 0 until count) {
                    val x = last - (count - 1 - i) * xScale
                    val yYaw = zero - history.yawAt(i) * scale
                    val yPitch = zero - history.pitchAt(i) * scale
                    if (i == 0) {
                        yawPath.moveTo(x, yYaw)
                        pitchPath.moveTo(x, yPitch)
                    } else {
                        yawPath.lineTo(x, yYaw)
                        pitchPath.lineTo(x, yPitch)
                    }
                }
                drawPath(yawPath, yawColor, style = stroke)
                drawPath(pitchPath, pitchColor, style = stroke)
                val radius = 3.5.dp.toPx()
                val y = zero - history.yawAt(count - 1) * scale
                drawRect(yawColor, Offset(last - radius, y - radius), Size(2 * radius, 2 * radius))
                drawCircle(pitchColor, radius, Offset(last, zero - history.pitchAt(count - 1) * scale))
            }
        }
    )
}
