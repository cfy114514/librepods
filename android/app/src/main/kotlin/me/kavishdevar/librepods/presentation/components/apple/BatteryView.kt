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

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import me.kavishdevar.librepods.R
import me.kavishdevar.librepods.core.devices.AirPodsModel
import me.kavishdevar.librepods.core.devices.AirPodsSpec
import me.kavishdevar.librepods.core.devices.AirPodsSpecs
import me.kavishdevar.librepods.core.devices.Battery
import me.kavishdevar.librepods.core.devices.BatteryComponent
import me.kavishdevar.librepods.core.devices.BatterySource
import me.kavishdevar.librepods.core.devices.BatteryStatus
import me.kavishdevar.librepods.data.app.Design
import me.kavishdevar.librepods.data.app.DesignSystem
import me.kavishdevar.librepods.presentation.design.LibrePodsTheme
import me.kavishdevar.librepods.presentation.icons.LocalIcons
import me.kavishdevar.librepods.presentation.utils.BatteryDisplay
import me.kavishdevar.librepods.presentation.utils.LocalDebugMode

@Composable
internal fun BatteryView(
    batteryList: Set<Battery>,
    spec: AirPodsSpec,
    textColor: Color = MaterialTheme.colorScheme.onSurface,
    artworkLimit: Dp = if (spec.isHeadset) 214.dp else 160.dp,
    video: (@Composable () -> Unit)? = null
) {
    val debug = LocalDebugMode.current
    val readings = remember(batteryList, spec, debug) { BatteryDisplay(batteryList, groupBuds = !debug, spec) }
    Column(
        modifier = Modifier.widthIn(max = 350.dp).fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // A settings item has unbounded height. Only the floating card limits its artwork further.
        Box(Modifier.fillMaxWidth().heightIn(max = artworkLimit), contentAlignment = Alignment.Center) {
            if (video != null && !readings.isHeadset) {
                video()
            } else if (spec.components.isEmpty()) {
                val icons = LocalIcons.current
                Icon(if (readings.isHeadset) icons.AirPodsMax else icons.Headphones, null,
                    Modifier.size(96.dp), tint = textColor)
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Image(painterResource(spec.primaryImageRes), null, Modifier.weight(1f))
                    spec.caseImageRes?.let { Image(painterResource(it), null, Modifier.weight(1f)) }
                }
            }
        }
        BatteryReadings(readings, textColor)
    }
}

@Composable
private fun BatteryReadings(readings: BatteryDisplay, textColor: Color) {
    if (readings.headset == null && readings.left == null && readings.right == null && readings.case == null) {
        Text(
            text = stringResource(R.string.battery_not_available),
            style = MaterialTheme.typography.bodyMedium, color = textColor, textAlign = TextAlign.Center
        )
        return
    }
    // A side icon and its percentage travel together. Wrap whole cells on small screens.
    FlowRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        val cell = Modifier.weight(1f)
        when {
            readings.headset != null ->
                BatteryIndicator(readings.headset, R.string.headphones, cell, textColor, showIcon = false)
            readings.pair != null ->
                BatteryIndicator(readings.pair, R.string.buds, cell, textColor, showIcon = false)
            else -> {
                readings.left?.let { BatteryIndicator(it, R.string.left, cell, textColor) }
                readings.right?.let { BatteryIndicator(it, R.string.right, cell, textColor) }
            }
        }
        readings.case?.let {
            BatteryIndicator(it, R.string.case_alt, cell, textColor, showIcon = readings.pair == null)
        }
    }
}

@Preview
@Composable
fun BatteryViewPreview() {
    val fakeBattery = setOf(
        Battery(BatteryComponent.LEFT, 85, BatteryStatus.CHARGING, BatterySource.AACP, System.currentTimeMillis()),
        Battery(BatteryComponent.RIGHT, 40, BatteryStatus.OPTIMIZED_CHARGING, BatterySource.AACP, System.currentTimeMillis()),
        Battery(BatteryComponent.CASE, 60, BatteryStatus.NOT_CHARGING, BatterySource.AACP, System.currentTimeMillis())
    )

    LibrePodsTheme(
        design = Design(
            system = DesignSystem.Apple,
        )
    ) {
        Box(
            modifier = Modifier
                .background(MaterialTheme.colorScheme.surfaceContainer)
                .padding(16.dp)
        ) {
            BatteryView(
                batteryList = fakeBattery,
                spec = AirPodsSpecs.getSpec(AirPodsModel.AIRPODS_PRO_2_USBC)
            )
        }
    }
}

@Preview
@Composable
fun BatteryViewHeadsetPreview() {
    LibrePodsTheme(
        design = Design(
            system = DesignSystem.Apple
        )
    ) {
        val fakeBatteryHeadset = setOf(
            Battery(BatteryComponent.HEADSET, 50, BatteryStatus.CHARGING, BatterySource.AACP, System.currentTimeMillis()),
        )

        Box(
            modifier = Modifier
                .background(MaterialTheme.colorScheme.surfaceContainer)
                .padding(16.dp)
        ) {
            BatteryView(
                batteryList = fakeBatteryHeadset,
                spec = AirPodsSpecs.getSpec(AirPodsModel.AIRPODS_MAX_2)
            )
        }
    }
}
