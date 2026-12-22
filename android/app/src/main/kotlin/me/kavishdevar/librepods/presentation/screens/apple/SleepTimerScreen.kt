package me.kavishdevar.librepods.presentation.screens.apple

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import me.kavishdevar.librepods.LibrePodsApplication
import me.kavishdevar.librepods.R
import me.kavishdevar.librepods.core.bluetooth.MacAddress
import me.kavishdevar.librepods.core.devices.AirPodsModel
import me.kavishdevar.librepods.core.devices.AppleDevice
import me.kavishdevar.librepods.data.listeningTarget
import me.kavishdevar.librepods.presentation.components.primitives.StyledButton
import me.kavishdevar.librepods.presentation.components.primitives.StyledInputField
import me.kavishdevar.librepods.presentation.components.primitives.StyledList
import me.kavishdevar.librepods.presentation.components.primitives.StyledScaffold
import me.kavishdevar.librepods.presentation.components.primitives.styledListItem
import me.kavishdevar.librepods.presentation.widgets.listeningLabel
import me.kavishdevar.librepods.timer.MAX_MINUTES
import me.kavishdevar.librepods.timer.SleepTimers
import me.kavishdevar.librepods.timer.runTimerTask
import me.kavishdevar.librepods.timer.timeLeft
import me.kavishdevar.librepods.utils.SleepTimerRecord
import me.kavishdevar.librepods.utils.remainingTimerMinutes
import me.kavishdevar.librepods.utils.sleepTimerRefreshDelay

@Composable
internal fun sleepTimerSummary(address: MacAddress): String? {
    val timers = (LocalContext.current.applicationContext as LibrePodsApplication).sleepTimers
    val records by timers.records.collectAsState()
    return timerSummary(timers, records[address.value.uppercase()])
}

@Composable
private fun timerSummary(timers: SleepTimers, timer: SleepTimerRecord?): String? {
    if (timer == null) return null
    val remaining by produceState(timer.timeLeft(timers.clock()), timer) {
        do {
            value = timer.timeLeft(timers.clock())
            val next = sleepTimerRefreshDelay(value, 0)
            if (next <= 0L) break
            delay(next)
        } while (true)
    }
    val label = stringResource(listeningLabel(timer.mode))
    val minutes = remainingTimerMinutes(remaining, 0)
    return when {
        timer.delivering && minutes == 0L -> null
        timer.delivering || minutes == 0L -> stringResource(R.string.sleep_timer_waiting, label)
        minutes >= 60 -> stringResource(R.string.sleep_timer_in_hours, minutes / 60, minutes % 60, label)
        else -> stringResource(R.string.sleep_timer_in_minutes, minutes, label)
    }
}

@Composable
internal fun SleepTimerRoute(device: AppleDevice, navigateBack: (() -> Unit)?) {
    val timers = (LocalContext.current.applicationContext as LibrePodsApplication).sleepTimers
    val records by timers.records.collectAsState()
    val metadata by device.metadata.collectAsState()
    val state by device.state.collectAsState()
    val timer = records[device.macAddress.value.uppercase()]
    val modes = if (metadata.model == AirPodsModel.UNKNOWN) emptyList()
        else listeningTarget(device.macAddress, device.aacp.sessionId, metadata, state).modes
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    fun edit(operation: suspend () -> Unit) {
        if (busy) return
        busy = true
        failed = false
        scope.launch {
            try {
                failed = !runTimerTask(operation)
            } finally {
                busy = false
            }
        }
    }
    SleepTimerScreen(
        modes = modes,
        summary = timerSummary(timers, timer),
        savedMode = timer?.mode,
        busy = busy,
        failed = failed,
        onStart = { minutes, mode -> edit { timers.start(device.macAddress, minutes, mode) } },
        onCancel = { if (timer != null) edit { timers.cancel(device.macAddress, timer.token) } },
        navigateBack = navigateBack
    )
}

@Composable
internal fun SleepTimerScreen(
    modes: List<Int>,
    summary: String?,
    savedMode: Int?,
    busy: Boolean,
    failed: Boolean,
    onStart: (Int, Int) -> Unit,
    onCancel: () -> Unit,
    navigateBack: (() -> Unit)?
) {
    val focus = LocalFocusManager.current
    val duration = rememberTextFieldState("30")
    val minutes = duration.text.toString().toIntOrNull()?.takeIf { it in 1..MAX_MINUTES }
    var choice by rememberSaveable(savedMode) { mutableStateOf(savedMode ?: modes.firstOrNull()) }
    val selected = choice?.takeIf { it in modes }
    StyledScaffold(title = stringResource(R.string.sleep_timer), navigateBack = navigateBack) { top, bottom ->
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Spacer(Modifier.height(top))
            if (summary != null) {
                Text(summary, style = MaterialTheme.typography.titleMedium)
                StyledButton(modifier = Modifier.fillMaxWidth(), enabled = !busy, onClick = onCancel) {
                    Text(stringResource(R.string.sleep_timer_cancel))
                }
            }
            Text(stringResource(R.string.sleep_timer_detail), style = MaterialTheme.typography.bodyMedium)
            if (modes.isEmpty()) {
                Text(stringResource(R.string.sleep_timer_unavailable))
            } else {
                StyledInputField(
                    inputState = duration,
                    focusRequester = remember { FocusRequester() },
                    placeholder = stringResource(R.string.sleep_timer_duration),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number)
                )
                if (minutes == null) Text(stringResource(R.string.sleep_timer_range), color = MaterialTheme.colorScheme.error)
                StyledList(title = stringResource(R.string.sleep_timer_mode)) {
                    modes.forEach { mode ->
                        styledListItem(
                            contentText = stringResource(listeningLabel(mode)),
                            selected = mode == selected,
                            enabled = !busy,
                            onClick = { choice = mode }
                        )
                    }
                }
                StyledButton(
                    modifier = Modifier.fillMaxWidth(),
                    enabled = !busy && minutes != null && selected != null,
                    onClick = {
                        focus.clearFocus()
                        if (minutes != null && selected != null) onStart(minutes, selected)
                    }
                ) {
                    Text(stringResource(if (summary == null) R.string.sleep_timer_starts else R.string.sleep_timer_replace))
                }
            }
            if (failed) Text(stringResource(R.string.sleep_timer_failed), color = MaterialTheme.colorScheme.error)
            Spacer(Modifier.height(bottom))
        }
    }
}
