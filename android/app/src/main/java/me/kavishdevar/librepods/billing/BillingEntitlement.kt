package me.kavishdevar.librepods.billing

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map

internal data class BillingEntitlement(
    val ready: Boolean = false, val premium: Boolean = false, val failed: Boolean = false
)

/** Loading a local flag must not emit a confirmed denial to device-control observers. */
internal fun BillingProvider.entitlementChanges(): Flow<BillingEntitlement> =
    if (this is FOSSBillingProvider) entitlement
    else isPremium.map { BillingEntitlement(ready = true, premium = it) }

internal class FossEntitlementState(private val onChanged: (BillingEntitlement) -> Unit = {}) {
    private val mutable = MutableStateFlow(BillingEntitlement())
    val state = mutable.asStateFlow()
    private var revision = 0L
    private var flags = 0
    private val pendingUnlock get() = flags and NativeFossEntitlement.PENDING_UNLOCK != 0

    @Synchronized fun beginRead(): Long? = revision.takeUnless { pendingUnlock }

    @Synchronized fun acceptRead(ticket: Long, premium: Boolean): Boolean =
        transition(NativeFossEntitlement.ACCEPT_READ, ticket, premium)

    @Synchronized fun failRead(ticket: Long) {
        transition(NativeFossEntitlement.FAIL_READ, ticket)
    }

    @Synchronized fun requestUnlock(): Long {
        transition(NativeFossEntitlement.REQUEST_UNLOCK)
        // A synchronous observer may have replaced the ticket during publication.
        return revision
    }

    @Synchronized fun pendingUnlockTicket(): Long? = revision.takeIf { pendingUnlock }

    @Synchronized fun completeUnlock(ticket: Long) {
        transition(NativeFossEntitlement.COMPLETE_UNLOCK, ticket)
    }

    @Synchronized fun failUnlock(ticket: Long) {
        transition(NativeFossEntitlement.FAIL_UNLOCK, ticket)
    }

    private fun transition(event: Int, ticket: Long = 0L, premium: Boolean = false): Boolean {
        val next = NativeFossEntitlement.transition(flags, event, revision, ticket, premium)
        flags = next and NativeFossEntitlement.STATE_MASK
        if (next and NativeFossEntitlement.ADVANCE_REVISION != 0) revision++
        if (next and NativeFossEntitlement.PUBLISH == 0) return false
        val value = BillingEntitlement(
            ready = next and NativeFossEntitlement.READY != 0,
            premium = next and NativeFossEntitlement.PREMIUM != 0,
            failed = next and NativeFossEntitlement.FAILED != 0,
        )
        mutable.value = value
        onChanged(value)
        return true
    }
}

private object NativeFossEntitlement {
    init { System.loadLibrary("librepods_core") }

    const val ACCEPT_READ = 0
    const val FAIL_READ = 1
    const val REQUEST_UNLOCK = 2
    const val COMPLETE_UNLOCK = 3
    const val FAIL_UNLOCK = 4

    const val READY = 1
    const val PREMIUM = 2
    const val FAILED = 4
    const val PENDING_UNLOCK = 8
    const val STATE_MASK = READY or PREMIUM or FAILED or PENDING_UNLOCK
    const val ADVANCE_REVISION = 16
    const val PUBLISH = 32

    external fun transition(flags: Int, event: Int, revision: Long, ticket: Long, premium: Boolean): Int
}
