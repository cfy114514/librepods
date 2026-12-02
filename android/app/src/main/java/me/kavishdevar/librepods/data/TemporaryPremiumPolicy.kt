package me.kavishdevar.librepods.data

internal data class TemporaryPremiumPlan(
    val remainingMillis: Long, val changes: Map<AppSetting, Any?> = emptyMap()
)

/** Retains the existing 28-day Play migration and build-specific paid cleanup. */
internal fun temporaryPremiumPlan(values: Map<AppSetting, Any>, play: Boolean, paid: Boolean, now: Long): TemporaryPremiumPlan {
    val expiry = values.getValue(AppSetting.PREMIUM_EXPIRY) as Long
    val upgraded = values.getValue(AppSetting.FOSS_UPGRADED) as Boolean
    val decision = NativeTemporaryPremium.resolve(expiry, now, play && upgraded, paid)
        ?: return TemporaryPremiumPlan(0)
    if (paid) return TemporaryPremiumPlan(decision[0], buildMap {
        val changes = decision[1]
        if (changes and NativeTemporaryPremium.CLEAR_EXPIRY != 0L) put(AppSetting.PREMIUM_EXPIRY, null)
        if (changes and NativeTemporaryPremium.CLEAR_UPGRADED != 0L) put(AppSetting.FOSS_UPGRADED, null)
    })
    return migrationResult(decision)
}

/** A null result leaves the device screen's existing entitlement untouched. */
internal fun temporaryPremiumMigration(expiry: Long, eligible: Boolean, now: Long): TemporaryPremiumPlan? =
    NativeTemporaryPremium.resolve(expiry, now, eligible, paid = false)?.let(::migrationResult)

private fun migrationResult(decision: LongArray): TemporaryPremiumPlan {
    val (remaining, flags, expiry) = decision
    val changes = when (flags) {
        NativeTemporaryPremium.SET_EXPIRY -> mapOf(AppSetting.PREMIUM_EXPIRY to expiry)
        NativeTemporaryPremium.CLEAR_EXPIRY or NativeTemporaryPremium.CLEAR_UPGRADED ->
            mapOf(AppSetting.PREMIUM_EXPIRY to null, AppSetting.FOSS_UPGRADED to null)
        else -> emptyMap()
    }
    return TemporaryPremiumPlan(remaining, changes)
}

private object NativeTemporaryPremium {
    init { System.loadLibrary("librepods_core") }

    const val CLEAR_EXPIRY = 1L
    const val CLEAR_UPGRADED = 2L
    const val SET_EXPIRY = 4L

    /** Remaining milliseconds, preference edit flags, and the replacement expiry when set. */
    external fun resolve(expiry: Long, now: Long, eligible: Boolean, paid: Boolean): LongArray?
}
