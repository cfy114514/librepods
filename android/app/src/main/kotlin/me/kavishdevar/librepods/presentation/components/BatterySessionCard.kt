package me.kavishdevar.librepods.presentation.components

import android.icu.text.MeasureFormat
import android.icu.util.Measure
import android.icu.util.MeasureUnit
import android.os.SystemClock
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import java.util.Locale
import kotlinx.coroutines.delay
import me.kavishdevar.librepods.R
import me.kavishdevar.librepods.core.bluetooth.aacp.AACPManager
import me.kavishdevar.librepods.core.devices.AirPodsSpec
import me.kavishdevar.librepods.data.BATTERY_SESSION_MAX_GAP_MS
import me.kavishdevar.librepods.data.BATTERY_SESSION_MIN_SPAN_MS
import me.kavishdevar.librepods.data.BatteryComponent
import me.kavishdevar.librepods.data.BatterySessionEstimateState
import me.kavishdevar.librepods.data.BatterySessionPartState
import me.kavishdevar.librepods.data.BatterySessionSeries
import me.kavishdevar.librepods.data.BatterySessionSidePresentation
import me.kavishdevar.librepods.data.BatterySessionSnapshot
import me.kavishdevar.librepods.data.batterySessionPresentation
import me.kavishdevar.librepods.presentation.components.primitives.StyledList

/** Wait for actual data when a card has no readings. Only a running estimate needs
 * intermediate ticks. Expire all other readings exactly after the allowed silence. */
internal fun BatterySessionSeries.nextRefresh(now: Long): Long? {
    val timestamp = lastReceivedAtElapsedMs ?: return null
    if (timestamp < 0 || timestamp > now) return null
    val age = now - timestamp
    if (age > BATTERY_SESSION_MAX_GAP_MS) return null
    val expiry = BATTERY_SESSION_MAX_GAP_MS - age + 1
    val first = observations.firstOrNull()?.receivedAtElapsedMs
    val estimating = state == BatterySessionPartState.DISCHARGING &&
        first != null && timestamp - first >= BATTERY_SESSION_MIN_SPAN_MS
    return if (estimating) minOf(expiry, 30_000L) else expiry
}

internal fun BatterySessionSnapshot.nextRefresh(now: Long): Long? {
    if (!connected) return null
    if (headset != null) return headset?.nextRefresh(now)
    val leftDelay = left.nextRefresh(now) ?: return right.nextRefresh(now)
    return minOf(leftDelay, right.nextRefresh(now) ?: leftDelay)
}

@Composable
internal fun BatterySessionCard(manager: AACPManager, spec: AirPodsSpec) {
    val snapshot by manager.batterySessions.collectAsStateWithLifecycle()
    if (!snapshot.connected) return
    val owner = LocalLifecycleOwner.current
    var now by remember(snapshot) { mutableLongStateOf(SystemClock.elapsedRealtime()) }
    LaunchedEffect(owner, snapshot) {
        owner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                now = SystemClock.elapsedRealtime()
                delay(snapshot.nextRefresh(now) ?: break)
            }
        }
    }
    BatterySessionContent(snapshot, now, spec)
}

@Composable
internal fun BatterySessionContent(
    snapshot: BatterySessionSnapshot, now: Long, spec: AirPodsSpec, modifier: Modifier = Modifier
) {
    if (!snapshot.connected) return
    val state = remember(snapshot, now) { batterySessionPresentation(snapshot.address, snapshot, now) }
    val single = spec.isHeadset || !spec.hasSeparateEarbuds && state.headset != null
    StyledList(modifier = modifier, title = stringResource(R.string.battery_session_title),
        description = stringResource(R.string.battery_session_description)) {
        item { _, _ ->
            Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp)) {
                if (single) {
                    BatterySessionSide(state.headset ?: BatterySessionSidePresentation(
                        BatteryComponent.HEADSET, BatterySessionEstimateState.WAITING
                    ))
                } else {
                    BatterySessionSide(state.left)
                    HorizontalDivider(Modifier.padding(vertical = 12.dp))
                    BatterySessionSide(state.right)
                }
            }
        }
    }
}

internal fun batteryDuration(minutes: Int, locale: Locale): String {
    val formatter = MeasureFormat.getInstance(locale, MeasureFormat.FormatWidth.SHORT)
    val hours = minutes / 60
    val remainder = minutes % 60
    return when {
        hours == 0 -> formatter.format(Measure(remainder, MeasureUnit.MINUTE))
        remainder == 0 -> formatter.format(Measure(hours, MeasureUnit.HOUR))
        else -> formatter.formatMeasures(Measure(hours, MeasureUnit.HOUR), Measure(remainder, MeasureUnit.MINUTE))
    }
}

@Composable
private fun batteryTimeRemaining(minutes: Int): String {
    if (minutes == 0) return stringResource(R.string.battery_session_rough_under_five)
    val locale = LocalConfiguration.current.locales[0]
    val duration = remember(minutes, locale) { batteryDuration(minutes, locale) }
    return stringResource(R.string.battery_session_rough_duration, duration)
}

@Composable
private fun BatterySessionSide(side: BatterySessionSidePresentation) {
    val name = stringResource(when (side.component) {
        BatteryComponent.HEADSET -> R.string.headphones
        BatteryComponent.LEFT -> R.string.left
        else -> R.string.right
    })
    val level = side.level?.let { stringResource(R.string.battery_session_level, it) }
    Column(Modifier.semantics(mergeDescendants = true) {}) {
        Text(if (level == null) name else "$name · $level", style = MaterialTheme.typography.titleSmall)
        Spacer(Modifier.height(4.dp))
        val message = when (side.state) {
            BatterySessionEstimateState.DISCONNECTED -> stringResource(R.string.battery_session_disconnected)
            BatterySessionEstimateState.WAITING -> stringResource(R.string.battery_session_waiting)
            BatterySessionEstimateState.CHARGING -> stringResource(R.string.battery_session_charging)
            BatterySessionEstimateState.UNAVAILABLE -> stringResource(R.string.battery_session_unavailable)
            BatterySessionEstimateState.STALE -> stringResource(R.string.battery_session_stale)
            BatterySessionEstimateState.CLOCK_CHANGED -> stringResource(R.string.battery_session_clock_changed)
            BatterySessionEstimateState.COLLECTING -> stringResource(R.string.battery_session_collecting)
            BatterySessionEstimateState.INSUFFICIENT_DRAIN -> stringResource(R.string.battery_session_insufficient_drain)
            BatterySessionEstimateState.ROUGH_ESTIMATE ->
                batteryTimeRemaining(requireNotNull(side.roughRemainingMinutes))
        }
        Text(message, style = MaterialTheme.typography.bodyMedium)
        if (side.points.size >= 2 && side.observedMinutes > 0) {
            Spacer(Modifier.height(4.dp))
            Text(stringResource(R.string.battery_session_trend, side.points.first().level,
                side.points.last().level, side.observedMinutes),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(8.dp))
            BatterySessionPlot(side)
        }
    }
}

/** Actual percentage points over elapsed time, on a fixed 0–100% vertical scale. */
@Composable
private fun BatterySessionPlot(side: BatterySessionSidePresentation) {
    val color = MaterialTheme.colorScheme.primary
    val grid = MaterialTheme.colorScheme.outlineVariant
    Box(Modifier.fillMaxWidth().height(52.dp).clearAndSetSemantics { }.drawWithCache {
        val first = side.points.first().receivedAtElapsedMs
        val span = (side.points.last().receivedAtElapsedMs - first).coerceAtLeast(1)
        val inset = 4.dp.toPx()
        val width = (size.width - inset * 2).coerceAtLeast(0f)
        val height = (size.height - inset * 2).coerceAtLeast(0f)
        val line = Path()
        var start = Offset.Zero
        var end = Offset.Zero
        side.points.forEachIndexed { index, point ->
            val x = inset + ((point.receivedAtElapsedMs - first).toDouble() / span * width).toFloat()
            val y = inset + (1f - point.level / 100f) * height
            if (index == 0) {
                start = Offset(x, y)
                line.moveTo(x, y)
            } else {
                line.lineTo(x, y)
            }
            end = Offset(x, y)
        }
        val area = Path().apply {
            addPath(line)
            lineTo(end.x, inset + height)
            lineTo(start.x, inset + height)
            close()
        }
        val fill = Brush.verticalGradient(listOf(color.copy(alpha = 0.16f), color.copy(alpha = 0.02f)))
        val stroke = Stroke(width = 2.dp.toPx())
        onDrawBehind {
            repeat(3) {
                val y = inset + it * height / 2
                drawLine(grid, Offset(inset, y), Offset(inset + width, y), strokeWidth = 1.dp.toPx())
            }
            drawPath(area, fill)
            drawPath(line, color, style = stroke)
            drawCircle(color, 2.dp.toPx(), start)
            drawCircle(color, 3.dp.toPx(), end)
        }
    })
}
