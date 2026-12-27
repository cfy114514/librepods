package me.kavishdevar.librepods.presentation.viewmodel

import android.content.ContentResolver
import android.net.Uri
import androidx.annotation.MainThread
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import java.io.IOException
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runInterruptible
import me.kavishdevar.librepods.BuildConfig
import me.kavishdevar.librepods.audio.RecordingCopyMode
import me.kavishdevar.librepods.audio.writeRecordingCopy
import me.kavishdevar.librepods.repository.SavedRecording

internal sealed interface RecordingExport {
    data object Idle : RecordingExport

    data class Options(
        val take: SavedRecording,
        val millis: Long,
        val mode: RecordingCopyMode = RecordingCopyMode.ORIGINAL
    ) : RecordingExport {
        // The library reads durations lazily. Only offer an effect if the take
        // can fit its minimum window even at the least favorable sample rate.
        fun supports(mode: RecordingCopyMode) = when (mode) {
            RecordingCopyMode.ORIGINAL -> true
            RecordingCopyMode.LOW_CUT -> millis >= 12
            RecordingCopyMode.DENOISE -> millis >= 640
        }

        fun suggestedName(): String {
            val time = Instant.ofEpochMilli(take.createdAt.toEpochMilliseconds())
            val stamp = DateTimeFormatter.ofPattern("yyyyMMdd_HHmmss", Locale.ROOT)
                .withZone(ZoneId.systemDefault()).format(time)
            val suffix = when (mode) {
                RecordingCopyMode.ORIGINAL -> ""
                RecordingCopyMode.LOW_CUT -> "_lowcut"
                RecordingCopyMode.DENOISE -> "_denoised"
            }
            return "LibrePods_$stamp$suffix.wav"
        }
    }

    data class Picking(val options: Options) : RecordingExport
    class Saving(val percent: StateFlow<Int>) : RecordingExport
    enum class Result : RecordingExport { SAVED, NO_PICKER, FAILED, CANCELLED }
}

/** Keep exactly one reviewed selection across rotations. Never persist a URI,
 * recording path or audio. An orphaned picker result cannot select another take. */
internal class RecordingExportViewModel : ViewModel() {
    private val current = MutableStateFlow<RecordingExport>(RecordingExport.Idle)
    val state = current.asStateFlow()
    private var writer: Job? = null

    @MainThread
    fun choose(take: SavedRecording, millis: Long) {
        if (current.value == RecordingExport.Idle) current.value = RecordingExport.Options(take, millis)
    }

    @MainThread
    fun select(mode: RecordingCopyMode) {
        val options = current.value as? RecordingExport.Options ?: return
        if (options.supports(mode)) current.value = options.copy(mode = mode)
    }

    @MainThread
    fun pick(launch: (String) -> Unit) {
        val options = current.value as? RecordingExport.Options ?: return
        current.value = RecordingExport.Picking(options)
        try {
            launch(options.suggestedName())
        } catch (_: RuntimeException) {
            if (current.value is RecordingExport.Picking) current.value = RecordingExport.Result.NO_PICKER
        }
    }

    @MainThread
    fun destination(resolver: ContentResolver, uri: Uri?) {
        val options = (current.value as? RecordingExport.Picking)?.options ?: return
        if (uri == null) {
            current.value = options
            return
        }
        if (!isExternalDocument(uri)) {
            current.value = RecordingExport.Result.FAILED
            return
        }
        val percent = MutableStateFlow(0)
        current.value = RecordingExport.Saving(percent.asStateFlow())
        writer = viewModelScope.launch {
            try {
                runInterruptible(Dispatchers.IO) {
                    writeRecordingCopy(
                        source = options.take.file,
                        expectedSize = options.take.sizeBytes,
                        mode = options.mode,
                        openOutput = { resolver.openOutputStream(uri, "wt") ?: throw IOException() },
                        checkActive = { ensureActive() },
                        progress = { percent.value = it }
                    )
                }
                ensureActive()
                current.value = RecordingExport.Result.SAVED
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                // An old provider may fail as its cancelled output is closed.
                ensureActive()
                current.value = RecordingExport.Result.FAILED
            }
        }
    }

    @MainThread
    fun dismiss() {
        current.value = when (current.value) {
            is RecordingExport.Saving -> {
                writer?.cancel()
                RecordingExport.Result.CANCELLED
            }
            is RecordingExport.Picking -> return
            else -> RecordingExport.Idle
        }
    }
}

private fun isExternalDocument(uri: Uri): Boolean {
    if (uri.scheme != ContentResolver.SCHEME_CONTENT || uri.path.isNullOrBlank()) return false
    // Android can prefix the authority with a user ID for cross-profile URIs.
    val authority = uri.authority?.substringAfterLast('@') ?: return false
    return authority.isNotBlank() && !authority.equals("${BuildConfig.APPLICATION_ID}.provider", ignoreCase = true)
}
