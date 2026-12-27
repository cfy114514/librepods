package me.kavishdevar.librepods.media

import androidx.annotation.MainThread
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

// Includes individual reads, saves and deletes across service replacements.
internal val mediaStorageWorker = Dispatchers.IO.limitedParallelism(1)

internal interface CurveFiles {
    fun hasCopies(): Boolean
    fun deleteCopies()
}

internal enum class Copies { UNKNOWN, CHECKING, NONE, AVAILABLE, DELETING, DELETED, READ_ERROR, DELETE_ERROR }

/** Available even when the service is stopped or the pair has been forgotten. */
@MainThread
internal class SavedMediaCurves(
    private val scope: CoroutineScope,
    private val files: CurveFiles,
    private val io: CoroutineDispatcher = mediaStorageWorker,
    private val changed: () -> Unit
) {
    private val status = MutableStateFlow(Copies.UNKNOWN)
    val state = status.asStateFlow()

    fun check() {
        if (status.value == Copies.CHECKING || status.value == Copies.DELETING) return
        request(clear = false)
    }

    fun deleteConfirmed() {
        if (status.value != Copies.AVAILABLE && status.value != Copies.DELETE_ERROR) return
        request(clear = true)
    }

    private fun request(clear: Boolean) {
        status.value = if (clear) Copies.DELETING else Copies.CHECKING
        scope.launch {
            status.value = try {
                val stillSaved = withContext(io) {
                    if (clear) files.deleteCopies()
                    files.hasCopies()
                }
                when {
                    clear && stillSaved -> Copies.DELETE_ERROR
                    clear -> Copies.DELETED
                    stillSaved -> Copies.AVAILABLE
                    else -> Copies.NONE
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                if (clear) Copies.DELETE_ERROR else Copies.READ_ERROR
            }
            // Even a failed deletion can have removed some pairs.
            if (clear) changed()
        }
    }
}
