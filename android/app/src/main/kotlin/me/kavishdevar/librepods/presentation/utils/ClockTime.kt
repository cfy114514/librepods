package me.kavishdevar.librepods.presentation.utils

import android.text.format.DateFormat
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLocale
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** A fixed observation time with seconds, using Android’s 12/24 hour preference. */
@Composable
internal fun clockTime(epochMillis: Long): String {
    val locale = LocalLocale.current.platformLocale
    val zone = ZoneId.systemDefault()
    val use24 = DateFormat.is24HourFormat(LocalContext.current)
    val formatter = remember(locale, zone, use24) {
        val pattern = DateFormat.getBestDateTimePattern(locale, if (use24) "Hms" else "hms")
        DateTimeFormatter.ofPattern(pattern, locale).withZone(zone)
    }
    return remember(formatter, epochMillis) { formatter.format(Instant.ofEpochMilli(epochMillis)) }
}
