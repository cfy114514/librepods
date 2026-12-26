package me.kavishdevar.librepods.presentation.screens.apple

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import java.text.DecimalFormat
import java.text.DecimalFormatSymbols
import me.kavishdevar.librepods.R
import me.kavishdevar.librepods.core.utils.HeadTracking
import me.kavishdevar.librepods.data.app.DesignSystem
import me.kavishdevar.librepods.presentation.components.primitives.MaterialButtonStyle
import me.kavishdevar.librepods.presentation.components.primitives.StyledButton
import me.kavishdevar.librepods.presentation.design.LocalDesign

@Composable
internal fun QuaternionVisualizer(tracker: HeadTracking) {
    val rotation = tracker.headQuaternion.collectAsState()
    val colors = MaterialTheme.colorScheme
    val axes = remember(colors) { listOf(colors.primary, colors.secondary, colors.tertiary, colors.outline) }
    val material = LocalDesign.current.system == DesignSystem.Material
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = colors.surfaceContainerHigh),
        shape = RoundedCornerShape(if (material) 16.dp else 28.dp)
    ) {
        BoxWithConstraints(Modifier.fillMaxWidth().padding(16.dp)) {
            if (maxWidth >= 164.dp + 156.dp * LocalDensity.current.fontScale.coerceAtLeast(1f)) {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    OrientationGlobe(rotation, axes, colors.onSurface)
                    OrientationReadings(tracker, rotation, axes)
                }
            } else {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    OrientationGlobe(rotation, axes, colors.onSurface)
                    OrientationReadings(tracker, rotation, axes)
                }
            }
        }
    }
}

@Composable
private fun OrientationGlobe(rotation: State<FloatArray>, colors: List<Color>, foreground: Color) {
    Spacer(
        Modifier.size(152.dp).drawWithCache {
            val orbit = MotionOrbit()
            val radius = size.minDimension * .46f
            val path = Path()
            val outline = Stroke(1.5.dp.toPx())
            val ring = Stroke(1.2.dp.toPx())
            val ringColors = colors.map { it.copy(alpha = .40f) }
            onDrawBehind {
                orbit.set(rotation.value)
                drawCircle(foreground.copy(alpha = .10f), radius, style = outline)
                for (plane in 0..2) {
                    path.reset()
                    for (i in 0 until MotionOrbit.STEPS) {
                        val pt = center + orbit.point(plane, i) * radius
                        if (i == 0) path.moveTo(pt.x, pt.y) else path.lineTo(pt.x, pt.y)
                    }
                    path.close()
                    drawPath(path, ringColors[plane], style = ring)
                }
                for (i in 0..2) {
                    val axis = orbit.axisAtDepth(i)
                    val point = center + orbit.axis(axis) * radius
                    val depth = orbit.depth(axis)
                    val color = colors[axis].copy(alpha = ((depth + 1.5f) / 2.5f).coerceIn(.35f, 1f))
                    drawLine(color, center, point, 3.dp.toPx(), cap = StrokeCap.Round)
                    drawCircle(color, if (depth >= 0) 5.dp.toPx() else 3.5.dp.toPx(), point)
                }
                drawCircle(foreground, 3.dp.toPx())
            }
        }
    )
}

@Composable
private fun OrientationReadings(tracker: HeadTracking, rotation: State<FloatArray>, colors: List<Color>) {
    val report = tracker.motionReport.collectAsState()
    val enabled by remember(report) { derivedStateOf { report.value?.hasOrientation == true } }
    val locale = LocalConfiguration.current.locales[0]
    val format = remember(locale) { DecimalFormat("+0.00;-0.00", DecimalFormatSymbols.getInstance(locale)) }
    val foreground = MaterialTheme.colorScheme.onSurface
    val track = foreground.copy(alpha = .12f)
    val q = rotation.value
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        for (i in 0..3) {
            val value = q[i]
            val color = colors[i]
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = "XYZW"[i].toString(),
                    color = foreground,
                    style = MaterialTheme.typography.labelMedium,
                    fontFamily = FontFamily.Monospace
                )
                Canvas(Modifier.weight(1f).height(6.dp)) {
                    val span = (size.width - size.height).coerceAtLeast(0f) / 2f
                    val left = center.copy(x = center.x - span)
                    val right = center.copy(x = center.x + span)
                    drawLine(track, left, right, size.height, cap = StrokeCap.Round)
                    val end = center + Offset(value.coerceIn(-1f, 1f) * span, 0f)
                    drawLine(color, center, end, size.height, cap = StrokeCap.Round)
                    drawCircle(color, size.height / 2f, end)
                }
                Text(
                    text = format.format(value.toDouble()),
                    color = foreground,
                    style = MaterialTheme.typography.labelMedium,
                    fontFamily = FontFamily.Monospace
                )
            }
        }
        StyledButton(
            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
            materialButtonStyle = MaterialButtonStyle.Outlined,
            enabled = enabled,
            onClick = tracker::recenter
        ) { Text(stringResource(R.string.motion_center)) }
    }
}
