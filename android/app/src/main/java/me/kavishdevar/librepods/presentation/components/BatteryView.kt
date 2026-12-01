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

@file:OptIn(ExperimentalEncodingApi::class)

package me.kavishdevar.librepods.presentation.components

import android.content.res.Configuration
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.res.imageResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import me.kavishdevar.librepods.R
import me.kavishdevar.librepods.data.Battery
import me.kavishdevar.librepods.data.BatteryComponent
import me.kavishdevar.librepods.data.BatteryStatus
import me.kavishdevar.librepods.data.isAvailableReading
import me.kavishdevar.librepods.presentation.theme.systemAppleColors
import kotlin.io.encoding.ExperimentalEncodingApi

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
