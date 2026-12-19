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

package me.kavishdevar.librepods.presentation.components

import android.content.res.Configuration
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.res.imageResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin
import me.kavishdevar.librepods.R
import me.kavishdevar.librepods.data.Battery
import me.kavishdevar.librepods.data.BatteryComponent
import me.kavishdevar.librepods.data.BatteryStatus
import me.kavishdevar.librepods.data.isAvailableReading
import me.kavishdevar.librepods.presentation.theme.LibrePodsTheme
import me.kavishdevar.librepods.presentation.theme.appleColors
import me.kavishdevar.librepods.presentation.theme.sfProFamily
import me.kavishdevar.librepods.presentation.theme.systemAppleColors

@Composable
fun BatteryView(
    batteryList: List<Battery>,
    budsRes: Int,
    caseRes: Int
) {
    val preview = LocalInspectionMode.current
    val readings = batteryList.toList()
    val (left, right, case, combined) = remember(readings, preview) {
        if (preview) previewBatteries(readings) else NativeBatteryView.select(readings)
    }

    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        Row(Modifier.widthIn(max = 500.dp), horizontalArrangement = Arrangement.Center) {
            BatteryColumn(budsRes, R.string.buds) {
                if (combined != null) {
                    BatteryIndicator(combined.level, combined.status)
                } else {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
                        left?.let { BatteryIndicator(it.level, it.status, "\uDBC6\uDCE5") }
                        if (left != null && right != null) Spacer(Modifier.width(16.dp))
                        right?.let { BatteryIndicator(it.level, it.status, "\uDBC6\uDCE8") }
                        if (left == null && right == null) Text("—", style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
            BatteryColumn(caseRes, R.string.case_alt) {
                if (case == null) Text("—", style = MaterialTheme.typography.bodyMedium)
                else BatteryIndicator(case.level, case.status, prefix = if (combined != null) "" else "\uDBC3\uDE6C")
            }
        }
    }
}

// Layoutlib does not load the Android JNI library when rendering a desktop preview.
private fun previewBatteries(readings: List<Battery>): BatteryIndicators {
    fun first(component: Int) = readings.find { it.component == component && it.isAvailableReading() }
    val left = first(BatteryComponent.LEFT)
    val right = first(BatteryComponent.RIGHT)
    val combined = if (left != null && right != null && left.status == right.status && left.level - right.level in -3..3) {
        if (left.level <= right.level) left else right
    } else null
    return BatteryIndicators(left, right, first(BatteryComponent.CASE), combined)
}

@Composable
private fun RowScope.BatteryColumn(image: Int, description: Int, content: @Composable () -> Unit) {
    Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
        Image(ImageBitmap.imageResource(image), stringResource(description), Modifier.fillMaxWidth().padding(8.dp))
        content()
    }
}

@Composable
private fun BatteryIndicator(
    batteryPercentage: Int,
    status: Int,
    prefix: String = "",
) {
    val isDarkTheme = isSystemInDarkTheme()
    val batteryTextColor = appleColors(isDarkTheme).onSurface
    val batteryFillColor =
        if (batteryPercentage > 25) if (isDarkTheme) Color(0xFF2ED158) else Color(0xFF35C759)
        else if (isDarkTheme) Color(0xFFFC4244) else Color(0xFFfe373C)

    val scaleAnim = remember { Animatable(0f) }
    val charging = status == BatteryStatus.CHARGING || status == BatteryStatus.OPTIMIZED_CHARGING
    val targetScale = if (charging) 1f else 0f

    LaunchedEffect(charging) {
        scaleAnim.animateTo(targetScale, animationSpec = tween(durationMillis = 250))
    }

    Column(
        modifier = Modifier.background(MaterialTheme.colorScheme.surfaceContainer).padding(4.dp), // just for haze to work
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(
            modifier = Modifier.padding(bottom = 4.dp), contentAlignment = Alignment.Center
        ) {
            val strokeWidthPx = with(LocalDensity.current) { 4.dp.toPx() }
            val gapFromCenterPx = with(LocalDensity.current) { 8.sp.toPx() }

            val trackColor = if (isDarkTheme) Color(0xFF272728) else Color(0xFFE3E3E8)
            val optimizedLimit = 0.8f
            val progress = batteryPercentage / 100f

            Canvas(modifier = Modifier.size(34.dp)) {
                val startAngle = -90f
                val stroke = Stroke(width = strokeWidthPx, cap = StrokeCap.Round)
                val optimized = status == BatteryStatus.OPTIMIZED_CHARGING
                val limit = if (optimized) optimizedLimit else 1f
                val charge = if (optimized) min(progress, limit) else progress
                drawArc(trackColor, if (optimized) startAngle else 0f, 360f * limit, false, style = stroke)
                drawArc(batteryFillColor, startAngle, 360f * charge, false, style = stroke)

                if (optimized) {
                    val angle = Math.toRadians((startAngle + 360f * limit).toDouble())
                    val direction = Offset(cos(angle).toFloat(), sin(angle).toFloat())
                    val outer = center + direction * (size.minDimension / 2 - strokeWidthPx)
                    val towardCenter = center - outer
                    val unit = towardCenter / towardCenter.getDistance()
                    drawLine(
                        color = if (batteryPercentage >= 80) batteryFillColor else trackColor,
                        start = outer - unit * strokeWidthPx / 2f,
                        end = center - unit * gapFromCenterPx,
                        strokeWidth = strokeWidthPx, cap = StrokeCap.Round
                    )
                }
            }

            Text(
                text = "\uDBC0\uDEE6", style = TextStyle(
                    fontSize = 14.sp,
                    fontFamily = sfProFamily,
                    color = batteryFillColor,
                    textAlign = TextAlign.Center
                ), modifier = Modifier.scale(scaleAnim.value)
            )
        }

        Spacer(modifier = Modifier.height(4.dp))

        Text(
            text = "$prefix $batteryPercentage%",
            color = batteryTextColor,
            style = TextStyle(
                fontSize = 14.sp,
                fontFamily = sfProFamily,
                textAlign = TextAlign.Center
            ),
        )
    }
}

internal data class BatteryIndicators(val left: Battery?, val right: Battery?, val case: Battery?, val combined: Battery?)

internal object NativeBatteryView {
    init { System.loadLibrary("librepods_core") }

    private external fun selectIndices(buffer: IntArray)

    fun select(readings: List<Battery>): BatteryIndicators {
        // Rust writes the four indices into the header. Each input record occupies three integers.
        val headerSize = 4
        val buffer = IntArray(headerSize + readings.size * 3)
        var offset = headerSize
        for (reading in readings) {
            buffer[offset++] = reading.component
            buffer[offset++] = reading.level
            buffer[offset++] = reading.status
        }
        selectIndices(buffer)
        fun reading(slot: Int) = readings.getOrNull(buffer[slot])
        return BatteryIndicators(reading(0), reading(1), reading(2), reading(3))
    }
}

@Preview(uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
fun BatteryViewPreview() {
    val fakeBattery = listOf(
        Battery(BatteryComponent.LEFT, 85, BatteryStatus.CHARGING),
        Battery(BatteryComponent.RIGHT, 40, BatteryStatus.OPTIMIZED_CHARGING),
        Battery(BatteryComponent.CASE, 60, BatteryStatus.NOT_CHARGING)
    )

    val bg = systemAppleColors().surfaceContainer

    Box(
        modifier = Modifier
            .background(bg)
            .padding(16.dp)
    ) {
        BatteryView(
            batteryList = fakeBattery,
            budsRes = R.drawable.airpods_pro_2_buds,
            caseRes = R.drawable.airpods_pro_2_case
        )
    }
}

@Preview(uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
fun BatteryIndicatorPreview() {
    LibrePodsTheme(m3eEnabled = false) {
        BatteryIndicator(
            batteryPercentage = 50,
            status = BatteryStatus.OPTIMIZED_CHARGING,
            prefix = "\uDBC6\uDCE5",
        )
    }
}
