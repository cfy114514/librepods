package me.kavishdevar.librepods.presentation.screens.apple

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.platform.LocalLocale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.flow.Flow
import me.kavishdevar.librepods.R
import me.kavishdevar.librepods.core.data.audio.MicrophoneState

/** Single writer on the UI thread. Reading the cursor from the canvas invalidates
 * the drawing when a column arrives, without recomposing the recording screen. */
internal class RecordingMeter {
    private val levels = FloatArray(CAPACITY)
    private var next by mutableIntStateOf(0)
    private var packet = -1L
    private var duration = -1L
    var size by mutableIntStateOf(0)
        private set
    var seconds by mutableLongStateOf(-1L)
        private set

    fun accept(sample: MicrophoneState) {
        if (!sample.isActive) {
            seconds = -1
            return
        }
        if (packet == sample.packetsReceived && duration == sample.durationMs) {
            seconds = duration.coerceAtLeast(0L) / 1000
            return
        }
        if (packet > sample.packetsReceived || duration > sample.durationMs) {
            size = 0
            next = 0
        }
        duration = sample.durationMs
        packet = sample.packetsReceived
        seconds = duration.coerceAtLeast(0L) / 1000
        levels[next] = if (sample.level.isFinite()) sample.level.coerceIn(0f, 1f) else 0f
        next = (next + 1) % CAPACITY
        if (size < CAPACITY) size++
    }

    fun newest(age: Int): Float {
        require(age in 0 until size)
        return levels[(next + CAPACITY - 1 - age) % CAPACITY]
    }

    fun snapshot(take: String) = listOf(take, packet, duration, FloatArray(size) { newest(size - it - 1) })

    companion object {
        const val CAPACITY = 240

        fun restore(take: String, saved: List<Any>): RecordingMeter? {
            if (saved.size != 4 || saved[0] != take) return null
            val lastPacket = saved[1] as? Long ?: return null
            val elapsed = saved[2] as? Long ?: return null
            val samples = saved[3] as? FloatArray ?: return null
            if (samples.size > CAPACITY || samples.any { it !in 0f..1f }) return null
            return RecordingMeter().apply {
                samples.copyInto(levels)
                size = samples.size
                next = size % CAPACITY
                packet = lastPacket
                duration = elapsed
                // The active recorder must supply the time after restoration.
            }
        }
    }
}

@Composable
internal fun RecordingMeterPanel(take: String, samples: Flow<MicrophoneState>) {
    val history = rememberSaveable(take, saver = listSaver(
        save = { meter: RecordingMeter -> meter.snapshot(take) },
        restore = { RecordingMeter.restore(take, it) }
    )) { RecordingMeter() }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(lifecycle, samples, history) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) { samples.collect(history::accept) }
    }

    val locale = LocalLocale.current.platformLocale
    val ink = MaterialTheme.colorScheme.error
    Column(Modifier.fillMaxSize()) {
        Canvas(
            Modifier.fillMaxWidth().weight(1f)
                .background(MaterialTheme.colorScheme.surfaceContainerHigh, RoundedCornerShape(28.dp))
                .padding(16.dp)
        ) {
            val width = 3.dp.toPx()
            val stride = 5.dp.toPx()
            val center = size.height / 2f
            val base = 4.dp.toPx().coerceAtMost(center)
            val visible = ((size.width + stride - width) / stride).toInt()
            repeat(minOf(history.size, visible)) { age ->
                val height = base + history.newest(age) * (center - base)
                drawRoundRect(
                    color = ink,
                    topLeft = Offset(size.width - width - age * stride, center - height),
                    size = Size(width, height * 2f),
                    cornerRadius = CornerRadius(width / 2f)
                )
            }
        }
        Spacer(Modifier.height(20.dp))
        val seconds = history.seconds
        Text(
            text = if (seconds < 0) stringResource(R.string.recorder_wait)
                else remember(locale, seconds) { "%02d:%02d".format(locale, seconds / 60, seconds % 60) },
            modifier = Modifier.fillMaxWidth(),
            textAlign = TextAlign.Center,
            style = if (seconds < 0) MaterialTheme.typography.bodyMedium else MaterialTheme.typography.displaySmall
        )
    }
}
