package me.kavishdevar.librepods.services

internal enum class TakeoverReason { MUSIC, CALL, REVERSE }

/** Fixed when the request is made. Socket, peer and preferences are still checked when used. */
@JvmInline
internal value class TakeoverPlan(private val flags: Int) {
    val actionIndex: Int get() = flags and 7
    val explicit: Boolean get() = flags and (1 shl 3) != 0
    val reverse: Boolean get() = flags and (1 shl 4) != 0
    val manual: Boolean get() = flags and (1 shl 5) != 0
    val clearReversal: Boolean get() = flags and (1 shl 6) != 0
    val music: Boolean get() = flags and (1 shl 7) != 0
    val call: Boolean get() = flags and (1 shl 8) != 0
    val markIncomingCall: Boolean get() = flags and (1 shl 9) != 0
    val captureHeadTracking: Boolean get() = flags and (1 shl 10) != 0
    val resumeHeadTracking: Boolean get() = flags and (1 shl 11) != 0
}

internal fun planTakeoverRequest(reason: TakeoverReason, manual: Boolean, headTracking: Boolean): TakeoverPlan =
    TakeoverPlan(NativeTakeoverPlan.resolve(reason.ordinal, manual, headTracking))

private object NativeTakeoverPlan {
    init { System.loadLibrary("librepods_core") }

    external fun resolve(reason: Int, manual: Boolean, headTracking: Boolean): Int
}
