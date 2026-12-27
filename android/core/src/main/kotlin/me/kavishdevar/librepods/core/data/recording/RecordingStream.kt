package me.kavishdevar.librepods.core.data.recording

import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.ReceiveChannel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import me.kavishdevar.librepods.core.data.audio.MicrophoneFrame
import me.kavishdevar.librepods.core.data.audio.MicrophoneState

enum class RecordingError { START, NO_AUDIO, DECODE, STORAGE, OVERFLOW, STOP }

class RecordingInput internal constructor(val recording: Recording, val session: Long, capacity: Int) {
    internal val incoming = Channel<MicrophoneFrame>(capacity)
    internal val levels = MutableStateFlow(MicrophoneState())
    val frames: ReceiveChannel<MicrophoneFrame> get() = incoming
    @Volatile var error: RecordingError? = null
        internal set
}

/**
 * Each take owns its input queue. Closing it preserves queued audio and never competes for a
 * free slot with the last frame. Device state is only published for the current take.
 */
internal class RecordingStream(
    private val capacity: Int = 128,
    private val publish: (RecordingState) -> Unit,
) {
    private val queue = Channel<RecordingInput>(1)
    val inputs: ReceiveChannel<RecordingInput> get() = queue
    private var active: RecordingInput? = null
    @get:Synchronized val busy get() = active != null
    private var recording = false

    @Synchronized fun reserve(output: Recording, session: Long): RecordingInput? {
        if (active != null) return null
        return RecordingInput(output, session, capacity).also { active = it }
    }

    @Synchronized fun accept(input: RecordingInput, started: Boolean): Boolean {
        if (active !== input || recording) return false
        if (!started || !queue.trySend(input).isSuccess) {
            input.incoming.cancel()
            complete(input, RecordingError.START)
            return false
        }
        recording = true
        publish(RecordingState(true, input.recording, levels = input.levels.asStateFlow()))
        return true
    }

    @Synchronized fun frame(frame: MicrophoneFrame) {
        val input = active ?: return
        if (input.error != null) return
        val result = input.incoming.trySend(frame)
        if (result.isFailure && !result.isClosed) {
            input.error = RecordingError.OVERFLOW
            input.incoming.close()
        }
    }

    @Synchronized fun progress(input: RecordingInput, state: MicrophoneState) {
        if (active === input && recording) input.levels.value = state
    }

    @Synchronized fun stop(id: String, session: Long): RecordingInput? {
        val input = active ?: return null
        if (!recording || input.session != session || input.recording.uuid.toString() != id) return null
        recording = false
        input.incoming.close()
        input.levels.value = MicrophoneState()
        publish(RecordingState(recording = input.recording))
        return input
    }

    @Synchronized fun complete(input: RecordingInput, error: RecordingError? = null) {
        if (active !== input) return
        active = null
        recording = false
        input.incoming.cancel()
        input.levels.value = MicrophoneState()
        publish(RecordingState(error = error ?: input.error))
    }

    @Synchronized fun disconnected() {
        val input = active ?: return
        active = null
        recording = false
        input.incoming.close()
        input.levels.value = MicrophoneState()
        publish(RecordingState())
    }
}
