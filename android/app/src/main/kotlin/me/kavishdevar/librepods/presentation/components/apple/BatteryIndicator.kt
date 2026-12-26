/*
    LibrePods - AirPods liberated from Apple’s ecosystem
    Copyright (C) 2025 LibrePods contributors

    This program is free software: you can redistribute it and/or modify
    it under the terms of the GNU General Public License as published by
    the Free Software Foundation, either version 3 of the License, or
    any later version.

    This program is distributed in the hope that it will be useful,
    but WITHOUT ANY WARRANTY; without even the implied warranty of
    MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
    GNU General Public License for more details.

    You should have received a copy of the GNU General Public License
    along with this program.  If not, see <https://www.gnu.org/licenses/>.
*/

package me.kavishdevar.librepods.presentation.components.apple


import android.content.res.Configuration
import androidx.annotation.StringRes
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import me.kavishdevar.librepods.R
import me.kavishdevar.librepods.core.devices.Battery
import me.kavishdevar.librepods.core.devices.BatteryComponent
import me.kavishdevar.librepods.core.devices.BatterySource
import me.kavishdevar.librepods.core.devices.BatteryStatus
import me.kavishdevar.librepods.data.app.Design
import me.kavishdevar.librepods.data.app.DesignSystem
import me.kavishdevar.librepods.presentation.design.LibrePodsTheme
import me.kavishdevar.librepods.presentation.icons.LocalIcons
import me.kavishdevar.librepods.presentation.utils.LocalDebugMode
import me.kavishdevar.librepods.presentation.utils.description
import me.kavishdevar.librepods.presentation.utils.isCharging
import me.kavishdevar.librepods.presentation.utils.rememberRelativeTime
import kotlin.math.cos
import kotlin.math.sin

private const val CHARGE_LIMIT = 0.8f
private const val START = -90f
private val limitDirection = Math.toRadians((START + 360f * CHARGE_LIMIT).toDouble()).let {
    Offset(cos(it).toFloat(), sin(it).toFloat())
}

@Composable
private fun BatteryRing(battery: Battery, color: Color, track: Color) {
    val scale = animateFloatAsState(if (battery.isCharging) 1f else 0f, tween(250), label = "charge")
    val optimized = battery.status == BatteryStatus.OPTIMIZED_CHARGING
    val limit = if (optimized) CHARGE_LIMIT else 1f
    val progress = (battery.level / 100f).coerceIn(0f, limit)
    Box(contentAlignment = Alignment.Center) {
        Canvas(Modifier.size(38.dp)) {
            val stroke = Stroke(width = 4.dp.toPx(), cap = StrokeCap.Round)
            val inset = Offset(stroke.width / 2, stroke.width / 2)
            val bounds = Size(size.width - stroke.width, size.height - stroke.width)
            drawArc(track, START, 360f * limit, false, inset, bounds, style = stroke)
            if (progress > 0f) {
                drawArc(color, START, 360f * progress, false, inset, bounds, style = stroke)
            }
            if (optimized) {
                drawLine(
                    color = if (progress >= limit) color else track,
                    start = center + limitDirection * (bounds.minDimension / 2),
                    end = center + limitDirection * 9.dp.toPx(),
                    strokeWidth = stroke.width, cap = StrokeCap.Round
                )
            }
        }
        Icon(
            imageVector = LocalIcons.current.Bolt, contentDescription = null, tint = color,
            modifier = Modifier.size(16.dp).graphicsLayer {
                scaleX = scale.value
                scaleY = scale.value
            }
        )
    }
}

@Composable
internal fun BatteryIndicator(
    battery: Battery,
    @StringRes label: Int,
    modifier: Modifier = Modifier,
    textColor: Color = MaterialTheme.colorScheme.onSurface,
    showIcon: Boolean = true
) {
    val dark = textColor.luminance() > 0.5f
    val stale = battery.status == BatteryStatus.DISCONNECTED
    val color = when {
        stale -> textColor.copy(alpha = 0.65f)
        battery.level <= 25 -> if (dark) Color(0xFFFC4244) else Color(0xFFDA2633)
        else -> if (dark) Color(0xFF2ED158) else Color(0xFF16994A)
    }
    val foreground = if (stale) color else textColor
    val description = battery.description(stringResource(label))
    Column(
        modifier = modifier.clearAndSetSemantics { contentDescription = description },
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        BatteryRing(battery, color, textColor.copy(alpha = 0.14f))
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            val icons = LocalIcons.current
            if (showIcon) {
                val icon = when (battery.component) {
                    BatteryComponent.LEFT -> icons.LeftCircleFill
                    BatteryComponent.RIGHT -> icons.RightCircleFill
                    BatteryComponent.CASE -> icons.AirPodsPro3CaseFill
                    BatteryComponent.HEADSET -> icons.AirPodsMax
                }
                Icon(icon, null, Modifier.size(16.dp), tint = foreground)
            }
            Text("${battery.level}%", style = MaterialTheme.typography.labelMedium, color = foreground, softWrap = false)
        }
        if (LocalDebugMode.current) {
            Text(
                "${battery.source} ${rememberRelativeTime(battery.timestamp)}",
                style = MaterialTheme.typography.bodySmall.copy(fontSize = 10.sp), color = foreground
            )
        }
    }
}

@Preview(uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
fun BatteryIndicatorPreview() {
    LibrePodsTheme(
        design = Design(
            system = DesignSystem.Material,
        )
    ) {
        BatteryIndicator(
            label = R.string.left,
            battery = Battery(
                component = BatteryComponent.LEFT,
                level = 85,
                status = BatteryStatus.CHARGING,
                source = BatterySource.AACP,
                timestamp = System.currentTimeMillis()
            ),
        )
    }
}
