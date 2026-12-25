package me.kavishdevar.librepods.translation

import me.kavishdevar.librepods.audio.CaptureLease
import me.kavishdevar.librepods.audio.CapturePhase
import me.kavishdevar.librepods.audio.CaptureSessions

internal enum class TranslationOutput { AIRPODS, CAPTIONS, SPEAKER }
internal typealias TranslationPhase = CapturePhase
internal enum class TranslationError {
    PERMISSION, MICROPHONE_BUSY, NO_RECOGNIZER, NO_TRANSLATOR, LANGUAGE_MODEL,
    NO_VOICE, NO_HEADPHONES, ROUTE_CHANGED, AUDIO, TRANSLATION, TIMEOUT, SERVICE
}
internal data class TranslationPair(val source: String, val target: String)
internal data class TranslationLine(val id: Long, val original: String, val translated: String = "")
internal data class TranslationState(
    val phase: TranslationPhase = TranslationPhase.IDLE,
    val pair: TranslationPair? = null, val output: TranslationOutput = TranslationOutput.AIRPODS,
    val partial: String = "", val lines: List<TranslationLine> = emptyList(),
    val error: TranslationError? = null, val skipped: Int = 0, val address: String? = null
)

internal class TranslationSessions : CaptureSessions<TranslationSessions.Lease, TranslationState>(TranslationState()) {
    class Lease internal constructor(override val id: Long, val pair: TranslationPair, val output: TranslationOutput, val address: String?) : CaptureLease {
        @Volatile override var active = true
            internal set
        internal var clearOnFinish = false
    }

    fun begin(pair: TranslationPair, output: TranslationOutput, address: String? = null): Lease? {
        if (pair.source.isBlank() || pair.target.isBlank() || pair.source == pair.target) return null
        val target = address.takeIf { output == TranslationOutput.AIRPODS }
        return startSession({ Lease(it, pair, output, target) }) {
            TranslationState(CapturePhase.STARTING, pair, output, address = target)
        }
    }
    @Synchronized fun clearTranscript() {
        // Leaving the page may race asynchronous service shutdown. Preserve live captions,
        // but do not surface the old conversation when the user next opens the page.
        current?.clearOnFinish = true
        updateIdle { it.withoutTranscript() }
    }
    private fun TranslationState.withoutTranscript() = copy(lines = emptyList(), skipped = 0, partial = "")
    fun listening(lease: Lease) = updateActive(lease) { it.copy(phase = CapturePhase.LISTENING) }
    fun partial(lease: Lease, text: String) = updateActive(lease) { it.copy(partial = text.take(1000)) }
    fun addLine(lease: Lease, line: TranslationLine?, skipped: Boolean = false) = updateActive(lease) {
        it.copy(
            partial = "",
            lines = if (line == null) it.lines else (it.lines + line).takeLast(12),
            skipped = if (skipped) (it.skipped + 1).coerceAtMost(999) else it.skipped
        )
    }
    fun translated(lease: Lease, id: Long, text: String) = updateActive(lease) {
        it.copy(lines = it.lines.map { line -> if (line.id == id) line.copy(translated = text.take(4000)) else line })
    }
    fun stop(lease: Lease? = current, error: TranslationError? = null): Lease? =
        stopSession(lease) { session, state ->
            session.active = false
            state.copy(phase = CapturePhase.STOPPING, partial = "", error = error ?: state.error)
        }
    fun finish(lease: Lease) = finishSession(lease) {
        lease.active = false
        val state = if (lease.clearOnFinish) it.withoutTranscript() else it
        state.copy(phase = CapturePhase.IDLE, partial = "", address = null)
    }
}

internal object LiveTranslationController {
    val sessions = TranslationSessions()
    val state = sessions.state
}

/** Final sentences only; slow models cannot accumulate an unlimited conversation backlog. */
internal class TranslationSentenceQueue(private val capacity: Int = 2, private val maxCharacters: Int = 1000) {
    data class Sentence(val id: Long, val text: String)
    data class Offer(val accepted: Sentence? = null, val skipped: Boolean = false)
    private val queue = ArrayDeque<Sentence>()
    private var nextId = 1L
    init { require(capacity > 0 && maxCharacters > 0) }
    @Synchronized fun offer(text: String): Offer {
        val value = text.trim()
        if (value.isEmpty()) return Offer()
        if (value.length > maxCharacters) return Offer(skipped = true)
        val dropped = queue.size == capacity
        if (dropped) queue.removeFirst()
        val sentence = Sentence(nextId++, value)
        queue.addLast(sentence)
        return Offer(sentence, dropped)
    }
    @Synchronized fun take(): Sentence? = queue.removeFirstOrNull()
    @Synchronized fun clear() = queue.clear()
}
