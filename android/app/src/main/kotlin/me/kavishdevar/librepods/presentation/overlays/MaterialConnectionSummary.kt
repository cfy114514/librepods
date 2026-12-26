package me.kavishdevar.librepods.presentation.overlays

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import me.kavishdevar.librepods.R
import me.kavishdevar.librepods.core.devices.AirPodsSpec
import me.kavishdevar.librepods.core.devices.Battery
import me.kavishdevar.librepods.core.devices.BatteryStatus
import me.kavishdevar.librepods.data.app.OverlayBatteryStyle
import me.kavishdevar.librepods.presentation.components.primitives.materialClick
import me.kavishdevar.librepods.presentation.design.LocalAccessibilitySettings
import me.kavishdevar.librepods.presentation.icons.LocalIcons
import me.kavishdevar.librepods.presentation.utils.BatteryDisplay
import me.kavishdevar.librepods.presentation.utils.description
import me.kavishdevar.librepods.presentation.utils.isCharging

@Composable
private fun DeviceBadge(iconName: String?, modifier: Modifier) {
    val icons = LocalIcons.current
    Icon(
        imageVector = iconName?.let(icons::fromName) ?: icons.Headphones,
        contentDescription = null,
        tint = MaterialTheme.colorScheme.onPrimaryContainer,
        modifier = modifier.background(MaterialTheme.colorScheme.primaryContainer, CircleShape).padding(8.dp)
    )
}

@Composable
private fun RowScope.DeviceTitle(name: String, status: String, size: Float = 16f, lines: Int = 1) {
    val colors = MaterialTheme.colorScheme
    Column(Modifier.weight(1f).padding(horizontal = 8.dp)) {
        Text(name, color = colors.onSurface, fontWeight = FontWeight.SemiBold,
            fontSize = size.sp, lineHeight = (size * 1.25f).sp, maxLines = lines, overflow = TextOverflow.Ellipsis)
        Text(status, color = if (LocalAccessibilitySettings.current.increaseContrast) colors.onSurface else colors.onSurfaceVariant,
            fontSize = (size * 0.8f).sp, lineHeight = (size * 1.1f).sp, maxLines = lines, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
internal fun RowScope.MaterialIslandSummary(
    name: String, status: String, iconName: String?, expanded: Boolean, titleSize: Float,
    level: Int, batteryStyle: OverlayBatteryStyle
) {
    val colors = MaterialTheme.colorScheme
    if (expanded) {
        DeviceBadge(iconName, Modifier.heightIn(max = 44.dp).fillMaxHeight().aspectRatio(1f))
        DeviceTitle(name, status, titleSize)
    } else {
        val icons = LocalIcons.current
        Icon(iconName?.let(icons::fromName) ?: icons.Headphones, contentDescription = name,
            tint = colors.onSurface, modifier = Modifier.weight(1f).fillMaxHeight())
    }
    if (batteryStyle == OverlayBatteryStyle.NONE) return
    val available = level in 0..100
    val label = if (available) "$level%" else stringResource(R.string.widget_unknown)
    val color = if (level in 0..20) colors.error else colors.primary
    BoxWithConstraints(
        (if (expanded) Modifier else Modifier.weight(1f, fill = false))
            .heightIn(max = 44.dp).fillMaxHeight().aspectRatio(1f)
            .clearAndSetSemantics { contentDescription = label },
        contentAlignment = Alignment.Center
    ) {
        if (available && batteryStyle != OverlayBatteryStyle.TEXT) {
            CircularProgressIndicator(
                progress = { level / 100f }, color = color, trackColor = colors.onSurface.copy(alpha = 0.14f),
                strokeWidth = maxHeight / 12f, modifier = Modifier.fillMaxSize()
            )
        }
        if (!available || batteryStyle != OverlayBatteryStyle.CIRCLE) {
            val textSize = with(LocalDensity.current) { (maxHeight * if (expanded) 0.25f else 0.38f).toSp() }
            Text(if (!available) "—" else if (expanded) label else level.toString(),
                color = colors.onSurface, fontWeight = FontWeight.SemiBold, fontSize = textSize, lineHeight = textSize)
        }
    }
}

@Composable
internal fun MaterialProximitySummary(
    name: String, spec: AirPodsSpec, batteries: Set<Battery>, connected: Boolean,
    showClose: Boolean, onClose: () -> Unit, showConnect: Boolean, onConnect: () -> Unit
) {
    val readings = BatteryDisplay(batteries, groupBuds = false, spec)
    val iconName = spec.genericIconName.takeIf { spec.components.isNotEmpty() || readings.isHeadset }
    val scroll = rememberScrollState()
    // Leave drag-to-dismiss in charge when the whole card is visible.
    Column(Modifier.fillMaxWidth().verticalScroll(scroll, enabled = scroll.maxValue > 0).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp, Alignment.CenterVertically)) {
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val available = maxWidth - if (showClose) 48.dp else 0.dp
            // Keep the status readable on a foldable cover display, especially at large font scales.
            val showBadge = available >= with(LocalDensity.current) { 64.dp + 124.sp.toDp() }
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (showBadge) DeviceBadge(iconName, Modifier.size(48.dp))
                DeviceTitle(name, stringResource(if (connected) R.string.island_connected_text else R.string.not_connected), lines = 2)
                if (showClose) {
                    IconButton(onClick = materialClick(onClose)) {
                        Icon(LocalIcons.current.Close, stringResource(R.string.hide_prox_card))
                    }
                }
            }
        }
        val cells = readings.headset?.let { listOf(it to R.string.headphones) } ?: listOfNotNull(
            readings.left?.let { it to R.string.left },
            readings.right?.let { it to R.string.right },
            readings.case?.let { it to R.string.case_alt }
        )
        if (cells.isEmpty()) {
            Text(stringResource(R.string.battery_not_available), color = MaterialTheme.colorScheme.onSurface)
        } else BoxWithConstraints(Modifier.fillMaxWidth()) {
            // A cover display or enlarged text may not fit three side-by-side percentages.
            val cellWidth = with(LocalDensity.current) { 24.dp + 16.sp.toDp() * 2.5f }
            if (maxWidth < cellWidth * cells.size + 8.dp * (cells.size - 1)) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    cells.forEach { (battery, label) ->
                        BatteryCell(battery, stringResource(label), Modifier.fillMaxWidth(), inlineValue = true)
                    }
                }
            } else {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    cells.forEach { (battery, label) ->
                        BatteryCell(battery, stringResource(label), Modifier.weight(1f), inlineValue = false)
                    }
                }
            }
        }
        if (showConnect) {
            Button(onClick = materialClick(onConnect), modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.primaryContainer,
                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer
                )) {
                Text(stringResource(R.string.connect))
            }
        }
    }
}

@Composable
private fun BatteryCell(battery: Battery, label: String, modifier: Modifier, inlineValue: Boolean) {
    val colors = MaterialTheme.colorScheme
    val charging = battery.isCharging
    val historical = battery.status == BatteryStatus.DISCONNECTED
    val percent = "${battery.level}%"
    val description = battery.description(label)
    val percentage = @Composable {
        Text(if (historical) "$percent*" else percent, style = MaterialTheme.typography.titleMedium,
            color = colors.onSurface, fontWeight = FontWeight.SemiBold, maxLines = 1)
    }
    Column(
        modifier.background(colors.primary.copy(alpha = 0.08f).compositeOver(colors.surfaceContainerHigh),
            RoundedCornerShape(16.dp))
            .clearAndSetSemantics { contentDescription = description }.padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(label, modifier = Modifier.weight(1f), style = MaterialTheme.typography.labelMedium,
                color = colors.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (charging) Icon(LocalIcons.current.Bolt, null, Modifier.size(16.dp), tint = colors.primary)
            if (inlineValue) percentage()
        }
        if (!inlineValue) percentage()
        LinearProgressIndicator(
            progress = { battery.level / 100f }, modifier = Modifier.fillMaxWidth(),
            color = if (battery.level <= 20 && !charging) colors.error else colors.primary,
            trackColor = colors.onSurface.copy(alpha = 0.14f), drawStopIndicator = {}
        )
    }
}
