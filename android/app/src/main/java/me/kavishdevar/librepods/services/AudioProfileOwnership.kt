package me.kavishdevar.librepods.services

/** Grants background reconnects only for profiles this process released or explicitly claimed. */
internal class AudioProfileOwnership(profiles: Set<Int>) {
    private val profiles = profiles.toSet()
    // Binder actions remain ordered, but never hold the monitor used by selection/revocation.
    private val policyLock = Any()
    enum class Operation { RELEASE, RESTORE, EXPLICIT_CONNECT }
    class Ticket internal constructor(
        val address: String, val epoch: Long, val operation: Operation,
        val profiles: Set<Int>, val releasedProfiles: Set<Int> = emptySet(),
        val restorable: Boolean = false, internal val grantEpoch: Long = 0
    )

    private var grantEpoch = 0L
    private data class MediaState(val address: String?, val epoch: Long, val lost: Boolean) {
        fun selectedAddress(peer: String) = address?.takeIf { it.equals(peer, ignoreCase = true) }
        fun mediaAddress(peer: String) = if (lost) null else selectedAddress(peer)
    }
    internal class MediaTicket internal constructor(val address: String, val epoch: Long)
    internal class SelectionTicket internal constructor(val address: String, val epoch: Long)
    @Volatile private var mediaState = MediaState(null, 0, false)

    // Hot callbacks read one immutable snapshot without acquiring the state monitor.
    fun captureMedia(peer: String): MediaTicket? {
        val state = mediaState
        return state.mediaAddress(peer)?.let { MediaTicket(it, state.epoch) }
    }

    fun isCurrentMedia(ticket: MediaTicket): Boolean = mediaState.let {
        it.epoch == ticket.epoch && it.mediaAddress(ticket.address) != null
    }

    fun isCurrentSnapshot(ticket: Ticket): Boolean = mediaState.let {
        it.epoch == ticket.epoch && it.selectedAddress(ticket.address) != null
    }

    fun captureSelection(peer: String): SelectionTicket? {
        val state = mediaState
        return state.selectedAddress(peer)?.let { SelectionTicket(it, state.epoch) }
    }

    fun allowsMediaControl(peer: String): Boolean = mediaState.mediaAddress(peer) != null

    @Synchronized fun beginExplicitConnectIfCurrent(
        selection: SelectionTicket, valid: () -> Boolean = { true }
    ): Ticket? = beginExplicitConnectIfCurrent(selection, valid, userInitiated = true)

    @Synchronized fun beginExplicitConnectIfCurrent(
        selection: SelectionTicket, valid: () -> Boolean = { true }, userInitiated: Boolean
    ): Ticket? {
        if (!matches(selection.address) || mediaState.epoch != selection.epoch || !valid() ||
            (!userInitiated && hasActiveUserConnect())) return null
        // A late task must never select its old peer again.
        return beginExplicitConnect(selection.address, userInitiated)
    }

    /** Admit user work atomically, so a passive claim cannot interrupt selection capture. */
    @Synchronized fun beginExplicitConnectIfSelected(peer: String, valid: () -> Boolean = { true }): Ticket? {
        if (!matches(peer) || !valid()) return null
        return beginExplicitConnect(peer)
    }

    private var restorePending = false
    private val released = mutableSetOf<Int>()
    private val claimed = mutableSetOf<Int>()
    private val pendingReleases = mutableMapOf<Int, Ticket>()
    private class ExplicitConnect(
        val ticket: Ticket, val userInitiated: Boolean, val pendingProfiles: MutableSet<Int>
    )
    private var activeExplicit: ExplicitConnect? = null

    // A new epoch invalidates queued work and publishes one coherent snapshot to media callbacks.
    private fun advanceEpoch(restoring: Boolean = false, peer: String? = mediaState.address, lost: Boolean = mediaState.lost) {
        activeExplicit = null
        restorePending = restoring
        mediaState = MediaState(peer, mediaState.epoch + 1, lost)
    }

    private fun hasActiveUserConnect(): Boolean = activeExplicit?.let {
        it.userInitiated && isCurrent(it.ticket)
    } == true

    @Synchronized fun select(peer: String?) {
        if (!mediaState.address.equals(peer, ignoreCase = true)) resetOwnership(peer, lost = false)
    }

    @Synchronized fun revoke(lost: Boolean = false) = resetOwnership(mediaState.address, lost)

    private fun resetOwnership(peer: String?, lost: Boolean) {
        grantEpoch++
        pendingReleases.clear()
        released.clear()
        claimed.clear()
        advanceEpoch(peer = peer, lost = lost)
    }

    @Synchronized fun claim(peer: String): Boolean {
        if (matches(peer) && hasActiveUserConnect()) return false
        select(peer)
        revoke()
        claimed.addAll(profiles)
        return true
    }

    @Synchronized fun socketClosed() = invalidateClaim()

    // A policy set to FORBIDDEN outlives the control socket. Keep accepted releases.
    private fun invalidateClaim() {
        claimed.clear()
        advanceEpoch()
    }

    @Synchronized fun cancelClaim() {
        if (claimed.isNotEmpty()) invalidateClaim()
    }

    /** BLE silence expires passive grants, not a user's selection or explicit request. */
    @Synchronized fun expireClaim() {
        // Restore eligibility reads this set again at execution. BLE-triggered connection
        // work has its own presence guard; accepted policy releases remain restorable.
        claimed.clear()
    }

    @Synchronized fun cancelPendingRestore() {
        if (restorePending) advanceEpoch()
    }

    @Synchronized fun localProfileConnected(peer: String, profile: Int) {
        if (!matches(peer)) return
        if (mediaState.lost) advanceEpoch(lost = false)
        released.remove(profile)
        claimed.remove(profile)
    }

    @Synchronized fun hasReleased(peer: String): Boolean =
        matches(peer) && !mediaState.lost && released.isNotEmpty()

    @Synchronized fun beginRelease(peer: String, restorable: Boolean): Ticket? {
        if (!matches(peer) || (restorable && mediaState.lost)) return null
        advanceEpoch()
        return Ticket(peer, mediaState.epoch, Operation.RELEASE, profiles, restorable = restorable, grantEpoch = grantEpoch)
    }

    @Synchronized fun beginRestore(peer: String): Ticket? {
        if (!matches(peer) || mediaState.lost || activeExplicit?.let { isCurrent(it.ticket) } == true) return null
        // Invalidate a pending release even when it has not yet granted a restore.
        advanceEpoch(restoring = true)
        // A policy call already in flight may forbid this profile after the wearer returns.
        // Its queued restore will run only if that call actually grants a release.
        val pending = pendingProfilesForRestore()
        val requested = released + claimed + pending
        if (requested.isEmpty()) return null
        return Ticket(peer, mediaState.epoch, Operation.RESTORE, requested, (released + pending).toSet(), grantEpoch = grantEpoch)
    }

    private fun pendingProfilesForRestore(): List<Int> {
        if (pendingReleases.isEmpty()) return emptyList()
        val candidates = LongArray(pendingReleases.size * 2)
        pendingReleases.entries.forEachIndexed { index, (profile, ticket) ->
            val flags = if (ticket.restorable) NativeAudioProfileOwnership.RESTORABLE else 0L
            candidates[index * 2] = (profile.toLong() and 0xffff_ffffL) or flags
            candidates[index * 2 + 1] = ticket.grantEpoch
        }
        return NativeAudioProfileOwnership.pendingForRestore(candidates, grantEpoch).asList()
    }

    @Synchronized fun beginExplicitConnect(peer: String): Ticket = beginExplicitConnect(peer, userInitiated = true)

    private fun beginExplicitConnect(peer: String, userInitiated: Boolean): Ticket {
        select(peer)
        revoke()
        return Ticket(peer, mediaState.epoch, Operation.EXPLICIT_CONNECT, profiles, grantEpoch = grantEpoch).also {
            // Reserve every profile before dispatch; a fast first callback cannot expose
            // the remaining profile to a passive claim before it has been enqueued.
            activeExplicit = ExplicitConnect(it, userInitiated, profiles.toMutableSet())
        }
    }

    /** Every dispatched, skipped, rejected or replaced profile must finish exactly once. */
    @Synchronized fun completeExplicitProfile(ticket: Ticket, profile: Int) {
        val active = activeExplicit ?: return
        if (active.ticket !== ticket || !isCurrent(ticket) || !active.pendingProfiles.remove(profile)) return
        // Completing the explicit ticket preserves the media epoch and accepted grants.
        if (active.pendingProfiles.isEmpty()) activeExplicit = null
    }

    /** Cancel an abandoned or timed-out producer without invalidating newer work. */
    @Synchronized fun abandonExplicitConnect(ticket: Ticket) {
        if (activeExplicit?.ticket === ticket && isCurrent(ticket)) activeExplicit = null
    }

    @Synchronized fun isCurrent(ticket: Ticket): Boolean =
        matches(ticket.address) && ticket.epoch == mediaState.epoch &&
            (ticket.operation != Operation.EXPLICIT_CONNECT ||
                activeExplicit?.let { it.ticket === ticket && it.pendingProfiles.isNotEmpty() } == true)

    /** Order Binder actions; recheck state at entry and after the uninterruptible action. */
    fun withCurrent(
        ticket: Ticket, profile: Int, valid: () -> Boolean = { true }, action: () -> Unit
    ): Boolean = synchronized(policyLock) {
        if (!valid() || !eligible(ticket, profile)) return@synchronized false
        action()
        isCurrent(ticket) && valid()
    }

    @Synchronized private fun eligible(ticket: Ticket, profile: Int): Boolean {
        if (!isCurrent(ticket) || profile !in ticket.profiles) return false
        return NativeAudioProfileOwnership.allowProfile(ticket.operation.ordinal,
            activeExplicit?.pendingProfiles?.contains(profile) == true, profile in released, profile in claimed)
    }

    /** Register only a policy write about to enter Binder, not a pending profile lookup. */
    fun applyReleasePolicy(
        ticket: Ticket, profile: Int, valid: () -> Boolean = { true }, changePolicy: () -> Boolean
    ): Boolean = synchronized(policyLock) {
        if (!valid()) return@synchronized false
        synchronized(this) {
            if (!isCurrent(ticket) || ticket.operation != Operation.RELEASE || profile !in ticket.profiles) return false
            pendingReleases[profile] = ticket
        }
        var accepted = false
        try {
            accepted = changePolicy()
            accepted
        } finally { recordReleased(ticket, profile, accepted) }
    }

    @Synchronized fun recordReleased(ticket: Ticket, profile: Int, accepted: Boolean) {
        val inFlight = pendingReleases[profile] === ticket
        if (inFlight) pendingReleases.remove(profile)
        if (ticket.operation != Operation.RELEASE) return
        if (NativeAudioProfileOwnership.grantRelease(isCurrent(ticket), inFlight && matches(ticket.address),
                ticket.grantEpoch, grantEpoch, ticket.restorable, mediaState.lost,
                profile in ticket.profiles, accepted)) released.add(profile)
    }

    @Synchronized fun recordRestored(ticket: Ticket, profile: Int) {
        if (!isCurrent(ticket) || ticket.operation != Operation.RESTORE) return
        released.remove(profile)
        claimed.remove(profile)
    }

    private fun matches(peer: String): Boolean = mediaState.selectedAddress(peer) != null
}

@JvmInline
internal value class AudioProfileReconnectPlan(private val flags: Int) {
    val skipProfile: Boolean get() = flags and 1 != 0
    val writePolicy: Boolean get() = flags and 2 != 0
    val stopOnPolicyRejection: Boolean get() = flags and 4 != 0
    val watchConnection: Boolean get() = flags and 8 != 0
    val resumeExisting: Boolean get() = flags and 16 != 0
    val resumeExplicit: Boolean get() = flags and 32 != 0

    fun allowsConnection(released: Boolean): Boolean = !released || writePolicy
}

internal fun planAudioProfileReconnect(
    operation: AudioProfileOwnership.Operation, headset: Boolean, a2dp: Boolean,
    canSetPolicy: Boolean, playWhenConnected: Boolean, hasSocket: Boolean
): AudioProfileReconnectPlan = AudioProfileReconnectPlan(NativeAudioProfileOwnership.reconnectPlan(
    operation.ordinal, headset, a2dp, canSetPolicy, playWhenConnected, hasSocket
))

private object NativeAudioProfileOwnership {
    init { System.loadLibrary("librepods_core") }

    const val RESTORABLE = 1L shl 32

    /** Alternating profile/flags and grant epoch in insertion order. */
    external fun pendingForRestore(candidates: LongArray, grantEpoch: Long): IntArray

    external fun allowProfile(operation: Int, stillPending: Boolean, released: Boolean, claimed: Boolean): Boolean

    external fun grantRelease(current: Boolean, inFlightForPeer: Boolean,
        ticketGrant: Long, grantEpoch: Long, restorable: Boolean, ownershipLost: Boolean,
        requested: Boolean, accepted: Boolean): Boolean

    external fun reconnectPlan(operation: Int, headset: Boolean, a2dp: Boolean,
        canSetPolicy: Boolean, playWhenConnected: Boolean, hasSocket: Boolean): Int
}
