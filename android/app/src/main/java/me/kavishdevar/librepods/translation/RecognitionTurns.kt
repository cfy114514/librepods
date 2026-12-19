package me.kavishdevar.librepods.translation

/** Each listen owns its callbacks. Cancellation and spoken output invalidate that ownership. */
internal class RecognitionTurns {
    private var lastIssued = 0L
    private var state = IDLE

    @Synchronized fun begin(): Long? {
        val next = NativeRecognition.nextTurn(state, lastIssued)
        // Native returns the previous ID when listening is blocked.
        if (next == lastIssued) return null
        lastIssued = next
        state = ACTIVE
        return next
    }

    @Synchronized fun accepts(id: Long): Boolean = state == ACTIVE && lastIssued == id

    @Synchronized fun complete(id: Long): Boolean {
        val next = NativeRecognition.transition(state, COMPLETE, lastIssued, id)
        if (next == state) return false
        state = next
        return true
    }

    @Synchronized fun pause() {
        state = NativeRecognition.transition(state, PAUSE, lastIssued, lastIssued)
    }

    @Synchronized fun resume() {
        state = NativeRecognition.transition(state, RESUME, lastIssued, lastIssued)
    }

    private companion object {
        const val IDLE = 0
        const val ACTIVE = 1

        const val COMPLETE = 0
        const val PAUSE = 1
        const val RESUME = 2
    }
}

internal enum class RecognitionFailureKind { SILENCE, BUSY, LANGUAGE_MODEL, PERMISSION, AUDIO, SERVICE }

@JvmInline
internal value class RecognitionFailureDecision(private val result: Long) {
    val retryMillis: Long? get() = result.takeIf { stopError == null }
    // Native reserves four values below the minimum signed retry delay for stop reasons.
    val stopError: TranslationError? get() = when (result) {
        Long.MIN_VALUE -> TranslationError.SERVICE
        Long.MIN_VALUE + 1 -> TranslationError.LANGUAGE_MODEL
        Long.MIN_VALUE + 2 -> TranslationError.PERMISSION
        Long.MIN_VALUE + 3 -> TranslationError.AUDIO
        else -> null
    }
}

/** The service counts each accepted busy callback before asking for its retry decision. */
internal fun planRecognitionFailure(kind: RecognitionFailureKind, busyCount: Int): RecognitionFailureDecision =
    RecognitionFailureDecision(NativeRecognition.failurePlan(kind.ordinal, busyCount))

private object NativeRecognition {
    init { System.loadLibrary("librepods_core") }

    external fun nextTurn(state: Int, lastIssued: Long): Long
    external fun transition(state: Int, event: Int, lastIssued: Long, callbackId: Long): Int
    external fun failurePlan(kind: Int, busyCount: Int): Long
}
