package me.kavishdevar.librepods.core.data.recording

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import me.kavishdevar.librepods.core.data.audio.MicrophoneState

private val silent = MutableStateFlow(MicrophoneState()).asStateFlow()

data class RecordingState(
    val isRecording: Boolean = false,
    val recording: Recording? = null,
    val error: RecordingError? = null,
    /** Only the visible meter collects this stream. A new take always owns a new stream. */
    val levels: StateFlow<MicrophoneState> = silent,
) {
    val finishing get() = recording != null && !isRecording
}
