package me.kavishdevar.librepods.presentation.screens.apple

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import kotlinx.coroutines.delay
import me.kavishdevar.librepods.core.bluetooth.aacp.LEVEL_CONFIRMATION_MS
import me.kavishdevar.librepods.core.devices.ConnectionState
import me.kavishdevar.librepods.presentation.viewmodel.AppleViewModel

/** A fast reconnect can conflate the intermediate disconnected state. */
@Composable
internal fun AppleViewModel.currentControlSession(): Long? {
    val status by connection.collectAsState()
    val generation by connectionNumber.collectAsState()
    return remember(this, status, generation) {
        controls.sessionId.takeIf { status == ConnectionState.CONNECTED }
    }
}

internal interface AccessoryEdit<T> {
    val pending: T?
    val submitted: T?
    fun report(level: T)
    fun unconfirmed(level: T) = report(level)
    fun flush()
}

/** Only an explicit gesture can stage a write. An incoming report can race the debounce. */
internal class AccessoryLevelEdit private constructor(
    initial: Int?,
    private val minimum: Int,
    private val fallback: Int,
    private val submit: (Int) -> Unit
) : AccessoryEdit<Int?> {
    private fun readable(level: Int?) = level?.takeIf { it in 0..100 }?.coerceAtLeast(minimum)
    private var baseline = readable(initial)
    override var pending by mutableStateOf<Int?>(null)
        private set
    override var submitted by mutableStateOf<Int?>(null)
        private set
    var value by mutableFloatStateOf((baseline ?: fallback).toFloat())
        private set

    override fun report(level: Int?) {
        baseline = readable(level)
        submitted = null
        if (baseline == pending) pending = null
        if (pending == null) value = (baseline ?: fallback).toFloat()
    }

    fun change(level: Float) {
        if (!level.isFinite()) return
        value = level.coerceIn(minimum.toFloat(), 100f)
        pending = value.toInt().takeUnless { it == baseline }
    }

    override fun flush() {
        val requested = pending ?: return
        pending = null
        if (requested == baseline) return
        baseline = requested
        submitted = requested
        submit(requested)
    }

    companion object {
        fun tone(initial: Int?, submit: (ByteArray) -> Unit) =
            AccessoryLevelEdit(initial, 15, 75) { submit(byteArrayOf(it.toByte(), 0x50)) }

        fun adaptive(initial: Int?, submit: (Int) -> Unit) = AccessoryLevelEdit(initial, 0, 50, submit)
    }
}

/** Changing owner (including loss of permission) discards the draft. Leaving the screen
 * flushes it to the original queue, which rechecks connection and permission at delivery. */
@Composable
internal fun <T, E : AccessoryEdit<T>> rememberLevelEdit(
    owner: Long?,
    reported: T,
    create: () -> E
): E {
    val currentOwner by rememberUpdatedState(owner)
    val edit = remember(owner) { create() }
    val latestReport by rememberUpdatedState(reported)
    LaunchedEffect(edit, reported) { edit.report(reported) }
    LaunchedEffect(edit, edit.pending) {
        if (owner == null || edit.pending == null) return@LaunchedEffect
        delay(100)
        if (currentOwner == owner) edit.flush()
    }
    LaunchedEffect(edit, edit.submitted) {
        if (edit.submitted == null) return@LaunchedEffect
        // The write may have been rejected. Never leave an unconfirmed value on screen.
        delay(LEVEL_CONFIRMATION_MS)
        edit.unconfirmed(latestReport)
    }
    DisposableEffect(edit) {
        onDispose { if (owner != null && currentOwner == owner) edit.flush() }
    }
    return edit
}
