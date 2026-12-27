package me.kavishdevar.librepods.media

import androidx.annotation.MainThread
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import me.kavishdevar.librepods.core.bluetooth.MacAddress
import me.kavishdevar.librepods.utils.AudioOwner

internal interface MediaProcessor {
    fun start(owner: AudioOwner, curve: MediaCurve, report: (MediaStatus) -> Unit)
    fun edit(curve: MediaCurve)
    fun checkPlayback()
    fun stop()
    fun close()
}

internal enum class MediaStorage {
    LOADING, READY, SAVING, DELETING, LOAD_ERROR, SAVE_ERROR, DELETE_ERROR
}

internal data class MediaState(
    val curve: MediaCurve = MediaCurve.flat,
    val saved: MediaCurve? = null,
    val status: MediaStatus = MediaStatus.OFF,
    val storage: MediaStorage = MediaStorage.LOADING
) {
    val enabled get() = status != MediaStatus.OFF
    val editable get() = storage == MediaStorage.READY || storage == MediaStorage.SAVE_ERROR
    val changed get() = curve != (saved ?: MediaCurve.flat)
}

/** Main owns edits and activation. Storage and the audio processor have
 * independent workers so a slow keystore cannot hold a route change. */
@MainThread
internal class MediaControl(
    private val main: CoroutineScope,
    private val current: (AudioOwner) -> Boolean,
    private val store: MediaStore,
    private val processor: MediaProcessor,
    private val io: CoroutineDispatcher = mediaStorageWorker,
    private val committed: CoroutineScope = main
) {
    private val states = MutableStateFlow<Map<AudioOwner, MediaState>>(emptyMap())
    val profiles = states.asStateFlow()
    private var active: AudioOwner? = null
    private var generation = 0L
    private var closed = false

    private fun live(owner: AudioOwner) = !closed && main.isActive && current(owner)
    private fun state(owner: AudioOwner) = if (live(owner)) states.value[owner] else null
    private fun set(owner: AudioOwner, next: MediaState) {
        states.value = states.value + (owner to next)
    }

    fun open(owner: AudioOwner) {
        if (!live(owner)) return
        sessionChanged(owner.address)
        if (owner in states.value) return
        set(owner, MediaState())
        disk(owner, MediaStorage.LOADING, MediaStorage.LOAD_ERROR) { store.load(it) }
    }

    fun retryLoad(owner: AudioOwner) {
        if (state(owner)?.storage != MediaStorage.LOAD_ERROR) return
        disk(owner, MediaStorage.LOADING, MediaStorage.LOAD_ERROR) { store.load(it) }
    }

    fun savedCopiesChanged() {
        for (owner in states.value.keys) {
            val before = state(owner) ?: continue
            // Storage work that is still pending is ordered after the cleanup.
            if (before.storage == MediaStorage.LOADING || before.storage == MediaStorage.SAVING ||
                before.storage == MediaStorage.DELETING) continue
            disk(owner, MediaStorage.LOADING, MediaStorage.LOAD_ERROR) { store.load(it) }
        }
    }

    fun save(owner: AudioOwner) {
        val before = state(owner) ?: return
        if (!before.editable || !before.changed) return
        disk(owner, MediaStorage.SAVING, MediaStorage.SAVE_ERROR) {
            store.save(it, before.curve)
            before.curve
        }
    }

    fun delete(owner: AudioOwner) {
        val before = state(owner) ?: return
        if (!before.editable && before.storage != MediaStorage.DELETE_ERROR &&
            before.storage != MediaStorage.LOAD_ERROR) return
        if (active == owner) disable()
        disk(owner, MediaStorage.DELETING, MediaStorage.DELETE_ERROR) {
            store.delete(it)
            null
        }
    }

    private fun disk(owner: AudioOwner, working: MediaStorage, error: MediaStorage, action: (String) -> MediaCurve?) {
        val before = state(owner) ?: return
        set(owner, before.copy(storage = working))
        // A confirmed save or deletion belongs to the app, even if the user
        // immediately stops the Bluetooth service. Only a live owner gets UI updates.
        val scope = if (working == MediaStorage.LOADING) main else committed
        scope.launch {
            val saved = try {
                withContext(io) { action(owner.address.value.uppercase()) }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                state(owner)?.let { set(owner, it.copy(storage = error)) }
                return@launch
            }
            val now = state(owner) ?: return@launch
            // Clearing saved copies from Settings must not suddenly raise the
            // volume, or erase a change which exists only in this connection.
            val keep = working == MediaStorage.LOADING && (before.enabled || before.changed)
            val curve = if (keep) before.curve else saved ?: MediaCurve.flat
            set(owner, now.copy(curve = curve, saved = saved, storage = MediaStorage.READY))
        }
    }

    fun edit(owner: AudioOwner, transform: (MediaCurve) -> MediaCurve) {
        val before = state(owner)?.takeIf { it.editable } ?: return
        val curve = transform(before.curve)
        if (curve == before.curve) return
        val storage = if (curve == (before.saved ?: MediaCurve.flat)) MediaStorage.READY else before.storage
        set(owner, before.copy(curve = curve, storage = storage))
        if (active == owner) processor.edit(curve)
    }

    fun finishImport(owner: AudioOwner, expected: MediaState, curve: MediaCurve): Boolean {
        if (!expected.editable || expected.enabled || state(owner) !== expected) return false
        edit(owner) { curve }
        return true
    }

    fun resetPlayer(owner: AudioOwner) {
        val before = state(owner) ?: return
        if (active != owner || !before.editable ||
            before.status != MediaStatus.NEED_PLAYER && before.status != MediaStatus.UNAVAILABLE) return
        // Discard possibly abandoned OPEN sessions. Never guess which one is live.
        disable()
        enable(owner, true)
    }

    fun enable(owner: AudioOwner, enabled: Boolean) {
        if (!enabled) {
            if (active == owner) disable()
            return
        }
        val before = state(owner) ?: return
        if (active == owner || !before.editable) return
        disable()
        active = owner
        val token = ++generation
        set(owner, before.copy(status = MediaStatus.WAITING))
        processor.start(owner, before.curve) { report ->
            main.launch {
                if (generation != token || active != owner) return@launch
                val latest = state(owner) ?: return@launch
                if (latest.status != report) set(owner, latest.copy(status = report))
            }
        }
    }

    private fun disable() {
        val owner = active ?: return
        active = null
        generation++
        processor.stop()
        states.value[owner]?.let { set(owner, it.copy(status = MediaStatus.OFF)) }
    }

    fun checkPlayback() {
        if (active != null) processor.checkPlayback()
    }

    fun sessionChanged(address: MacAddress) {
        for (owner in states.value.keys) {
            if (owner.address != address || live(owner)) continue
            if (active == owner) disable()
            states.value = states.value - owner
        }
    }

    fun close() {
        if (closed) return
        closed = true
        disable()
        states.value = emptyMap()
        processor.close()
    }
}
