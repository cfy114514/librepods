package me.kavishdevar.librepods.presentation.screens

import android.content.Intent
import android.os.SystemClock
import android.provider.Settings
import androidx.annotation.StringRes
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.flow.Flow
import me.kavishdevar.librepods.LibrePodsApplication
import me.kavishdevar.librepods.R
import me.kavishdevar.librepods.core.bluetooth.ble.BLEManager.ScanStatus
import me.kavishdevar.librepods.core.bluetooth.ble.NearbyReadings
import me.kavishdevar.librepods.core.bluetooth.ble.NearbySignal
import me.kavishdevar.librepods.core.devices.AirPodsSpec
import me.kavishdevar.librepods.core.devices.AirPodsSpecs
import me.kavishdevar.librepods.core.devices.AppleDevice
import me.kavishdevar.librepods.core.devices.DeviceComponent
import me.kavishdevar.librepods.data.DisplayBattery
import me.kavishdevar.librepods.presentation.components.primitives.StyledScaffold
import me.kavishdevar.librepods.presentation.icons.LocalIcons
import me.kavishdevar.librepods.presentation.utils.clockTime

@Composable
internal fun NearbyRoute(device: AppleDevice, navigateBack: (() -> Unit)?) {
    val context = LocalContext.current
    val service by (context.applicationContext as LibrePodsApplication).activeService.collectAsStateWithLifecycle()
    key(device, service) {
        val metadata by device.metadata.collectAsStateWithLifecycle()
        val spec = AirPodsSpecs.getSpec(metadata.model)
        NearbyScreen(
            name = metadata.name.ifBlank { spec.name },
            spec = spec,
            readings = device.nearbyReadings,
            enabled = service?.bluetoothEnabled?.collectAsStateWithLifecycle()?.value ?: true,
            status = service?.scanState?.collectAsStateWithLifecycle()?.value,
            navigateBack = navigateBack,
            history = key(metadata.model) { reportedBatteries(device) },
            openBluetooth = {
                runCatching { context.startActivity(Intent(Settings.ACTION_BLUETOOTH_SETTINGS)) }
                    .onFailure { runCatching { context.startActivity(Intent(Settings.ACTION_SETTINGS)) } }
            }
        )
    }
}

internal fun scanMessage(enabled: Boolean, status: ScanStatus?): Int? = when {
    !enabled -> R.string.devices_bluetooth_off
    status == null -> R.string.support_service
    status == ScanStatus.STARTING -> R.string.connection_health_starting
    status == ScanStatus.RETRYING -> R.string.support_scan_retry
    status == ScanStatus.PAUSED -> R.string.nearby_paused
    status != ScanStatus.LISTENING -> R.string.support_scan_unavailable
    else -> null
}

@Composable
internal fun NearbyScreen(
    name: String,
    spec: AirPodsSpec,
    readings: Flow<NearbyReadings>,
    enabled: Boolean,
    status: ScanStatus?,
    navigateBack: (() -> Unit)?,
    history: List<DisplayBattery> = emptyList(),
    openBluetooth: () -> Unit
) {
    val message = scanMessage(enabled, status)
    StyledScaffold(title = stringResource(R.string.find_nearby), navigateBack = navigateBack) { top, bottom ->
        Column(
            modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState())
                .padding(start = 20.dp, end = 20.dp, top = top + 20.dp, bottom = bottom + 28.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Column(
                modifier = Modifier.widthIn(max = 720.dp).fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                Text(name, Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineSmall)
                if (message != null) {
                    Text(stringResource(message), style = MaterialTheme.typography.bodyLarge)
                    if (!enabled || status == ScanStatus.UNAVAILABLE) {
                        Button(onClick = openBluetooth) {
                            Text(stringResource(R.string.connection_health_bluetooth_settings))
                        }
                    }
                } else {
                    key(readings, spec) { LiveMeters(spec, readings) }
                    Text(stringResource(R.string.nearby_guidance), style = MaterialTheme.typography.bodyLarge)
                    Text(
                        stringResource(if (spec.isHeadset) R.string.nearby_quiet_headset else R.string.nearby_quiet),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.bodyMedium
                    )
                }
                NearbyBatteryCard(history, spec)
            }
        }
    }
}

private enum class CueSource {
    Off, Headphones, Case;

    fun signal(readings: NearbyReadings): NearbySignal? = when (this) {
        Off -> null
        Headphones -> readings.earbuds
        Case -> readings.case
    }
}

@Composable
private fun LiveMeters(spec: AirPodsSpec, readings: Flow<NearbyReadings>) {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val haptics by rememberUpdatedState(LocalHapticFeedback.current)
    var source by remember { mutableStateOf(CueSource.Off) }
    val cue = remember { NearbySignalCue() }
    var sawCase by remember { mutableStateOf(false) }
    // A back-stack entry or paused app must never retain the last signal or keep listening.
    val current by produceState(NearbyReadings(), lifecycle, readings) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            try {
                readings.collect { report ->
                    value = report
                    if (report.case != null) sawCase = true
                    if (source != CueSource.Off &&
                        cue.update(source.signal(report), SystemClock.elapsedRealtime())) {
                        haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                    }
                }
            } finally {
                value = NearbyReadings()
                source = CueSource.Off
                cue.select(null)
                sawCase = false
            }
        }
    }
    val icons = LocalIcons.current
    val headphones = icons.fromName(spec.genericIconName) ?: icons.Headphones
    val case = spec.components.firstOrNull { it.type == DeviceComponent.CASE }
    val caseIcon = case?.let { icons.fromName(it.iconName) } ?: icons.AirPodsPro3Case
    val showCase = case != null || (!spec.isHeadset && sawCase)
    val earLabel = if (spec.hasSeparateEarbuds) R.string.buds else R.string.headphones
    val colors = MaterialTheme.colorScheme
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val wide = maxWidth >= 536.dp * LocalDensity.current.fontScale.coerceAtLeast(1f)
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            maxItemsInEachRow = if (wide) 2 else 1,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            SignalMeter(Modifier.weight(1f), headphones, earLabel,
                current.earbuds, current.lastEarbudsAtMillis, colors.primary)
            if (showCase) {
                SignalMeter(Modifier.weight(1f), caseIcon, R.string.case_alt,
                    current.case, current.lastCaseAtMillis, colors.tertiary)
            }
        }
    }
    CueOptions(source, earLabel, showCase) { next ->
        if (next != source) {
            cue.select(next.signal(current))
            source = next
            haptics.performHapticFeedback(HapticFeedbackType.ContextClick)
        }
    }
}

@Composable
private fun CueOptions(
    selected: CueSource,
    @StringRes earLabel: Int,
    showCase: Boolean,
    onSelect: (CueSource) -> Unit
) {
    Column {
        Text(stringResource(R.string.nearby_vibration), style = MaterialTheme.typography.titleSmall)
        FlowRow(modifier = Modifier.fillMaxWidth().selectableGroup()) {
            for (source in CueSource.entries) {
                if (source == CueSource.Case && !showCase) continue
                val label = when (source) {
                    CueSource.Off -> R.string.off
                    CueSource.Headphones -> earLabel
                    CueSource.Case -> R.string.case_alt
                }
                Row(
                    modifier = Modifier.heightIn(min = 48.dp)
                        .selectable(selected == source, role = Role.RadioButton) { onSelect(source) }
                        .padding(start = 4.dp, end = 16.dp, top = 8.dp, bottom = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    RadioButton(selected = selected == source, onClick = null)
                    Text(stringResource(label), style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
    }
}

@Composable
private fun SignalMeter(
    modifier: Modifier,
    icon: ImageVector,
    @StringRes label: Int,
    signal: NearbySignal?,
    lastSeen: Long?,
    accent: Color
) {
    val colors = MaterialTheme.colorScheme
    val trend = when (signal?.trend) {
        null -> R.string.nearby_waiting
        NearbySignal.Trend.SAMPLING -> R.string.nearby_measuring
        NearbySignal.Trend.STRONGER -> R.string.nearby_stronger
        NearbySignal.Trend.WEAKER -> R.string.nearby_weaker
        NearbySignal.Trend.STEADY -> R.string.nearby_steady
    }
    Surface(
        modifier = modifier.semantics(mergeDescendants = true) {},
        shape = RoundedCornerShape(24.dp),
        color = colors.surface
    ) {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Icon(icon, null, Modifier.size(30.dp), tint = accent)
                Text(stringResource(label), style = MaterialTheme.typography.titleMedium)
            }
            // The empty track is reserved for silence. Bars show relative power, not a distance.
            Canvas(Modifier.fillMaxWidth().height(36.dp)) {
                val count = 12
                val active = if (signal == null) 0 else 1 + (signal.dbm + 95).coerceIn(0, 60) * (count - 1) / 60
                val slot = size.width / count
                val width = slot * 0.78f
                val outline = Stroke(width = minOf(1.dp.toPx(), width / 4))
                repeat(count) { index ->
                    val position = if (layoutDirection == LayoutDirection.Ltr) index else count - 1 - index
                    val height = size.height * (index + 4) / (count + 3)
                    // Hollow slots remain distinct in grayscale and in low light.
                    val filled = index < active
                    val inset = if (filled) 0f else outline.width / 2
                    drawRoundRect(
                        color = if (filled) accent else colors.outline,
                        topLeft = Offset(position * slot + (slot - width) / 2 + inset, size.height - height + inset),
                        size = Size(width - inset * 2, height - inset * 2),
                        cornerRadius = CornerRadius(minOf(width, height) / 4),
                        style = if (filled) Fill else outline
                    )
                }
            }
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.Start),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(stringResource(trend), style = MaterialTheme.typography.bodyLarge)
                if (signal != null) {
                    Text("${signal.dbm} dBm", color = accent, style = MaterialTheme.typography.titleMedium)
                } else if (lastSeen != null) {
                    Text(stringResource(R.string.nearby_last_signal, clockTime(lastSeen)),
                        color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
    }
}
