package me.kavishdevar.librepods.core.data.recording

data class RecordingState(
    val isRecording: Boolean = false,
    val recording: Recording? = null,
    val error: RecordingError? = null,
) {
    val finishing get() = recording != null && !isRecording
}
