package me.kavishdevar.librepods.services

/** Tracks observed and applied speech transitions. */
internal class ConversationAwarenessState {
    enum class Change { LOWER, RESTORE, NONE }
    var isSpeaking = false
        private set

    fun applyDesired(speaking: Boolean): Change {
        if (isSpeaking == speaking) return Change.NONE
        isSpeaking = speaking
        return if (speaking) Change.LOWER else Change.RESTORE
    }

    fun reset() { isSpeaking = false }
}
