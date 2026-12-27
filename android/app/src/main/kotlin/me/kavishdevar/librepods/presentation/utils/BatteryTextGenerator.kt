package me.kavishdevar.librepods.presentation.utils

import android.icu.text.RelativeDateTimeFormatter
import android.icu.text.RelativeDateTimeFormatter.RelativeDateTimeUnit
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalLocale
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive

internal data class BatteryAge(val count: Long, val unit: RelativeDateTimeUnit, val refreshIn: Long)

internal fun batteryAge(elapsedMillis: Long): BatteryAge {
    val elapsed = elapsedMillis.coerceAtLeast(0)
    fun age(step: Long, unit: RelativeDateTimeUnit) = BatteryAge(elapsed / step, unit, step - elapsed % step)
    return when {
        elapsed < 60_000 -> age(1_000, RelativeDateTimeUnit.SECOND)
        elapsed < 3_600_000 -> age(60_000, RelativeDateTimeUnit.MINUTE)
        else -> age(3_600_000, RelativeDateTimeUnit.HOUR)
    }
}

/** Debug timestamps follow the visible unit. Resume with the current age after time off screen. */
@Composable
internal fun rememberRelativeTime(timestampMillis: Long, now: () -> Long = System::currentTimeMillis): String {
    if (timestampMillis <= 0) return "—"
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val locale = LocalLocale.current.platformLocale
    val formatter = remember(locale) { RelativeDateTimeFormatter.getInstance(locale) }
    fun read() = batteryAge(now() - timestampMillis)
    var age by remember(timestampMillis) { mutableStateOf(read()) }
    LaunchedEffect(timestampMillis, lifecycle, now) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (isActive) {
                age = read()
                delay(age.refreshIn)
            }
        }
    }
    return remember(age.count, age.unit, formatter) {
        if (age.count == 0L) formatter.format(0.0, age.unit)
        else formatter.formatNumeric(-age.count.toDouble(), age.unit)
    }
}
