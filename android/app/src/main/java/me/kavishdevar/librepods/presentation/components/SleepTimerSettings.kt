package me.kavishdevar.librepods.presentation.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import android.content.SharedPreferences
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import me.kavishdevar.librepods.R
import me.kavishdevar.librepods.data.NoiseControlMode
import me.kavishdevar.librepods.presentation.theme.LibrePodsTheme
import me.kavishdevar.librepods.utils.SleepTimerManager
import me.kavishdevar.librepods.utils.sleepTimerRefreshDelay

@Composable
fun SleepTimerSettings(
    endAt: Long,
    currentMode: Int,
    targetMode: Int,
    onStartTimer: (Int, Int) -> Long,
    onCancelTimer: () -> Unit,
    initiallyOpen: Boolean = false,
    availableModes: List<Int> = listOf(1, 3, 4, 2),
) {
    var timerEndAt by remember(endAt) { mutableLongStateOf(endAt) }
    var activeTargetMode by remember(targetMode) { mutableIntStateOf(targetMode) }
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    var showSheet by remember(initiallyOpen) { mutableStateOf(initiallyOpen) }
    var selectedMode by remember(targetMode) { mutableIntStateOf(targetMode) }
    var durationText by remember { mutableStateOf("90") }
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val preview = LocalInspectionMode.current
    var awaitingDelivery by remember { mutableStateOf(false) }
    LaunchedEffect(availableModes, selectedMode) {
        if (selectedMode !in availableModes) selectedMode = availableModes.firstOrNull() ?: 0
    }

    fun refreshTimer() {
        timerEndAt = SleepTimerManager.endAt(context)
        activeTargetMode = SleepTimerManager.targetMode(context)
        awaitingDelivery = SleepTimerManager.isAwaitingDelivery(context)
    }

    DisposableEffect(context, lifecycle, preview) {
        val prefs = if (preview) null else context.getSharedPreferences("settings", android.content.Context.MODE_PRIVATE)
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (key?.startsWith("sleep_timer_") == true && lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) {
                refreshTimer()
                now = System.currentTimeMillis()
            }
        }
        prefs?.registerOnSharedPreferenceChangeListener(listener)
        onDispose { prefs?.unregisterOnSharedPreferenceChangeListener(listener) }
    }

    LaunchedEffect(lifecycle, preview) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            if (!preview) refreshTimer()
            snapshotFlow { timerEndAt }.collectLatest { deadline ->
                while (true) {
                    now = System.currentTimeMillis()
                    val pause = sleepTimerRefreshDelay(deadline, now)
                    if (pause == 0L) break
                    delay(pause)
                }
            }
        }
    }

    val isActive = timerEndAt > now
    val title = stringResource(R.string.sleep_timer)
    val description = timerDescription(timerEndAt, now, activeTargetMode, awaitingDelivery)
    StyledList(title = title) {
        StyledListItem(
            name = title, description = description,
            onClick = { showSheet = true },
            leadingContent = {
                Text(
                    text = "◷",
                    color = MaterialTheme.colorScheme.primary,
                    fontSize = 25.sp,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.size(28.dp)
                )
            }
        )
    }

    if (showSheet) {
        StyledBottomSheet(
            visible = true, onDismiss = { showSheet = false },
            backdrop = rememberLayerBackdrop(), opaque = true
        ) { _, _ ->
            val duration = durationText.toIntOrNull()
            val canStart = duration != null && duration in timerMinutes && selectedMode in availableModes

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 16.dp)
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth()
                )

                Spacer(modifier = Modifier.height(16.dp))

                Text(
                    text = stringResource(
                        R.string.sleep_timer_current_mode,
                        modeLabel(currentMode)
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.65f),
                    modifier = Modifier.fillMaxWidth()
                )

                Spacer(modifier = Modifier.height(16.dp))

                TimerDuration(durationText, duration) { durationText = it }
                Spacer(Modifier.height(20.dp))
                TimerModePicker(availableModes, selectedMode) { selectedMode = it }
                Spacer(Modifier.height(20.dp))

                if (isActive) {
                    TextButton(
                        onClick = {
                            onCancelTimer()
                            timerEndAt = 0L
                            showSheet = false
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(stringResource(R.string.cancel_sleep_timer))
                    }
                }

                Button(
                    onClick = {
                        if (!canStart) return@Button
                        val minutes = duration
                        activeTargetMode = selectedMode
                        timerEndAt = onStartTimer(minutes, selectedMode)
                        showSheet = false
                    },
                    enabled = canStart,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(56.dp),
                    shape = RoundedCornerShape(28.dp)
                ) {
                    Text(stringResource(R.string.start_timer))
                }
            }
        }
    }
}

private val timerMinutes = 1..(24 * 60)

@Composable
private fun timerDescription(deadline: Long, now: Long, mode: Int, awaitingDelivery: Boolean): String {
    if (deadline <= now) return stringResource(R.string.sleep_timer_not_set)
    if (awaitingDelivery) return stringResource(R.string.sleep_timer_waiting_connection)
    val minutes = SleepTimerManager.remainingMinutes(deadline, now)
    val label = modeLabel(mode)
    return if (minutes >= 60) {
        stringResource(R.string.sleep_timer_active_hours, label, minutes / 60, minutes % 60)
    } else {
        stringResource(R.string.sleep_timer_active_minutes, label, minutes)
    }
}

@Composable
private fun TimerDuration(text: String, minutes: Int?, onChange: (String) -> Unit) {
    val colors = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(28.dp)
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(
            stringResource(R.string.sleep_timer_duration), style = MaterialTheme.typography.bodyLarge,
            modifier = Modifier.weight(1f)
        )
        Row(
            Modifier.width(244.dp).height(56.dp).clip(shape).border(1.dp, colors.outlineVariant, shape)
                .padding(horizontal = 2.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center
        ) {
            DurationStep("−", enabled = (minutes ?: 1) > timerMinutes.first) {
                onChange(((minutes ?: 90) - 5).coerceAtLeast(timerMinutes.first).toString())
            }
            DurationDivider()
            BasicTextField(
                value = text, onValueChange = { onChange(it.filter(Char::isDigit).take(4)) }, singleLine = true,
                textStyle = MaterialTheme.typography.titleMedium.copy(color = colors.onSurface, textAlign = TextAlign.Center),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.width(52.dp)
            )
            DurationDivider()
            Text(
                stringResource(R.string.minutes_short), style = MaterialTheme.typography.bodyLarge,
                color = colors.onSurfaceVariant, modifier = Modifier.padding(horizontal = 12.dp)
            )
            DurationStep("+", enabled = (minutes ?: 0) < timerMinutes.last) {
                onChange(((minutes ?: 0) + 5).coerceAtMost(timerMinutes.last).toString())
            }
        }
    }
}

@Composable
private fun TimerModePicker(modes: List<Int>, selectedMode: Int, onSelect: (Int) -> Unit) {
    val colors = MaterialTheme.colorScheme
    Text(
        stringResource(R.string.sleep_timer_choose_mode),
        style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Medium
    )
    Spacer(Modifier.height(8.dp))
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(colors.surfaceContainer).padding(4.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        for (mode in modes) {
            val selected = selectedMode == mode
            val fill = if (selected) colors.primary.copy(alpha = 0.12f) else Color.Transparent
            Box(
                Modifier.weight(1f).clip(RoundedCornerShape(14.dp)).background(fill)
                    .clickable { onSelect(mode) }.padding(vertical = 12.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    modeLabel(mode), style = MaterialTheme.typography.labelMedium,
                    color = if (selected) colors.primary else colors.onSurface, textAlign = TextAlign.Center, maxLines = 1
                )
            }
        }
    }
}

@Composable
private fun DurationDivider() {
    Box(Modifier.width(1.dp).height(24.dp).background(MaterialTheme.colorScheme.outlineVariant))
}

@Composable
private fun DurationStep(symbol: String, enabled: Boolean, onClick: () -> Unit) {
    IconButton(onClick = onClick, enabled = enabled) {
        Text(symbol, style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun modeLabel(mode: Int): String =
    stringResource((NoiseControlMode.fromWire(mode) ?: NoiseControlMode.OFF).labelRes)

@Preview(name = "Sleep timer card", showBackground = true)
@Composable
private fun SleepTimerSettingsCardPreview() = SleepTimerPreview(open = false)

@Preview(name = "Sleep timer sheet", showBackground = true)
@Composable
private fun SleepTimerSettingsSheetPreview() = SleepTimerPreview(open = true)

@Composable
private fun SleepTimerPreview(open: Boolean) {
    LibrePodsTheme(m3eEnabled = false) {
        Box(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainer).padding(16.dp)) {
            SleepTimerSettings(
                endAt = 0L, currentMode = 3, targetMode = 1,
                onStartTimer = { _, _ -> 0L }, onCancelTimer = {}, initiallyOpen = open
            )
        }
    }
}
