package me.kavishdevar.librepods.presentation.screens.apple

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import me.kavishdevar.librepods.R
import me.kavishdevar.librepods.core.data.heartrate.HeartRateSample
import me.kavishdevar.librepods.database.heartrate.HEART_RATE_HISTORY_LIMIT
import me.kavishdevar.librepods.presentation.components.primitives.StyledConfirmationDialog
import me.kavishdevar.librepods.presentation.components.primitives.StyledListItem
import me.kavishdevar.librepods.presentation.components.primitives.StyledListItemOrientation
import me.kavishdevar.librepods.presentation.components.primitives.StyledToggle
import kotlin.math.roundToInt

@Composable
internal fun HeartRateHistory(
    enabled: Boolean,
    samples: List<HeartRateSample>?,
    onEnabledChange: (Boolean) -> Unit,
    onClear: suspend () -> Unit,
) {
    val scope = rememberCoroutineScope()
    var clearing by remember { mutableStateOf(false) }
    StyledToggle(
        label = stringResource(R.string.hrm_keep),
        description = pluralStringResource(R.plurals.hrm_keep_description, HEART_RATE_HISTORY_LIMIT, HEART_RATE_HISTORY_LIMIT),
        checked = enabled,
        enabled = !clearing,
        onCheckedChange = { if (!clearing) onEnabledChange(it) }
    )
    if (samples.isNullOrEmpty()) {
        if (enabled || samples == null) {
            Text(
                stringResource(if (samples == null) R.string.hrm_history_unavailable else R.string.hrm_history_empty),
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.padding(horizontal = 16.dp)
            )
        }
        return
    }

    // Discard an open confirmation if the history goes away, even temporarily.
    var confirm by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    val bpm = remember(samples) { samples.map { it.bpm } }
    val low = bpm.min()
    val high = bpm.max()
    val mean = bpm.average().roundToInt()
    StyledListItem(
        onClick = null,
        content = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(pluralStringResource(R.plurals.hrm_history_summary, bpm.size, bpm.size, mean))
                Text(
                    stringResource(R.string.hrm_history_detail, low, high),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (bpm.size > 1) RecentReadings(bpm, low, high, mean)
            }
        },
        orientation = StyledListItemOrientation.Vertical,
    )
    StyledListItem(
        contentText = stringResource(R.string.hrm_history_clear),
        enabled = !clearing,
        onClick = { confirm = true }
    )
    if (failed) {
        Text(
            stringResource(R.string.hrm_history_clear_failure),
            color = MaterialTheme.colorScheme.error,
            modifier = Modifier.padding(horizontal = 16.dp)
        )
    }
    StyledConfirmationDialog(
        visible = confirm,
        title = stringResource(R.string.hrm_history_clear),
        message = stringResource(R.string.hrm_history_clear_hint),
        confirmText = stringResource(R.string.hrm_history_clear_action),
        dismissText = stringResource(R.string.cancel),
        onConfirm = {
            confirm = false
            if (!clearing) {
                failed = false
                clearing = true
                if (enabled) onEnabledChange(false)
                scope.launch(start = CoroutineStart.UNDISPATCHED) {
                    try {
                        // Once confirmed, finish this local delete even if the screen
                        // closes while Room is waiting for an in-flight sample.
                        withContext(NonCancellable) { onClear() }
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (_: Exception) {
                        failed = true
                    } finally {
                        clearing = false
                    }
                }
            }
        },
        onDismiss = { confirm = false }
    )
}

// Ordinal dots avoid implying uninterrupted monitoring during gaps between readings.
@Composable
private fun RecentReadings(bpm: List<Int>, low: Int, high: Int, mean: Int) {
    val color = MaterialTheme.colorScheme.primary
    Canvas(Modifier.fillMaxWidth().height(80.dp)) {
        val margin = 4.dp.toPx()
        val width = (size.width - margin * 2).coerceAtLeast(0f)
        val center = (high + low) * 0.5f
        val span = (high - low).coerceAtLeast(20)
        fun y(value: Int) = size.height * 0.5f - (value - center) / span * (size.height - margin * 2)
        drawLine(color.copy(alpha = 0.3f), Offset(0f, y(mean)), Offset(size.width, y(mean)), 1.dp.toPx())
        val delta = width / bpm.lastIndex
        val radius = (delta * 0.4f).coerceIn(1.dp.toPx(), 3.dp.toPx())
        bpm.forEachIndexed { index, value ->
            drawCircle(color, radius, Offset(margin + delta * index, y(value)))
        }
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(stringResource(R.string.hrm_history_start), style = MaterialTheme.typography.labelSmall)
        Text(stringResource(R.string.hrm_history_end), style = MaterialTheme.typography.labelSmall)
    }
}
