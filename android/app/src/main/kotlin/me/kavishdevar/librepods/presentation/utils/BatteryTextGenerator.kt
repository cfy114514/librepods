package me.kavishdevar.librepods.presentation.utils

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlin.time.Duration.Companion.seconds

@Composable
fun rememberRelativeTime(timestampMillis: Long): String {
    var currentTime by remember { mutableLongStateOf(System.currentTimeMillis()) }

    LaunchedEffect(timestampMillis) {
        while (isActive) {
            delay(1.seconds)
            currentTime = System.currentTimeMillis()
        }
    }

    val diffMillis = currentTime - timestampMillis
    if (diffMillis < 1000L) return "now"

    val totalSeconds = diffMillis / 1000
    val hours = totalSeconds / 3600
    val minutes = (totalSeconds % 3600) / 60
    val seconds = totalSeconds % 60

    return when {
        hours > 0 -> "${hours}h ${minutes}m ago"
        minutes > 0 -> "${minutes}m ${seconds}s ago"
        else -> "${seconds}s ago"
    }
}
