package me.kavishdevar.librepods.presentation.screens.apple

import android.content.res.Resources
import me.kavishdevar.librepods.R
import me.kavishdevar.librepods.data.HearingChannel
import me.kavishdevar.librepods.data.HearingSettings
import java.text.NumberFormat

internal enum class HearingTarget(val label: Int) {
    Both(R.string.att_both_ears), Left(R.string.left), Right(R.string.right);

    fun channel(profile: HearingSettings) = if (this == Right) profile.right else profile.left

    // Apply each change to that ear's own data, including in the shared editor.
    fun edit(profile: HearingSettings, change: (HearingChannel) -> HearingChannel) = profile.copy(
        left = if (this == Right) profile.left else change(profile.left),
        right = if (this == Left) profile.right else change(profile.right)
    )

    companion object {
        fun initial(profile: HearingSettings, custom: Boolean): HearingTarget {
            val (left, right) = profile
            return if (custom || left.amplification != right.amplification || left.tone != right.tone ||
                left.noiseReduction != right.noiseReduction || left.conversationBoost != right.conversationBoost
            ) Left else Both
        }
    }
}

/** Built only while reviewing. Keep the exact proposed values out of saved state and logs. */
internal fun Resources.describeHearingChanges(
    original: HearingSettings,
    proposed: HearingSettings,
    custom: Boolean
): String {
    val locale = configuration.locales[0]
    fun NumberFormat.precise() = apply {
        maximumFractionDigits = 48
        isGroupingUsed = false
    }
    val percent = NumberFormat.getPercentInstance(locale).precise()
    val shortPercent = NumberFormat.getPercentInstance(locale).apply { maximumFractionDigits = 2 }
    val decimal = NumberFormat.getNumberInstance(locale).precise()
    fun number(value: Float, control: Boolean = false): String {
        val digits = value.toString().toBigDecimal()
        return if (control) percent.format(digits) else decimal.format(digits)
    }
    fun state(enabled: Boolean) = getString(if (enabled) R.string.on else R.string.off)
    val changes = mutableListOf<String>()
    fun line(label: String, from: String, to: String) {
        if (from != to) changes.add("$label\n$from → $to")
    }
    if (custom) line(getString(R.string.transparency_mode), state(original.enabled), state(proposed.enabled))

    fun ear(side: String, before: HearingChannel, after: HearingChannel) {
        fun label(id: Int) = "$side · ${getString(id)}"
        fun level(id: Int, from: Float, to: Float) {
            if (from == to) return
            val old = shortPercent.format(from)
            val next = shortPercent.format(to)
            if (old != next) line(label(id), old, next)
            else line(label(id), number(from, true), number(to, true))
        }
        level(R.string.amplification, before.amplification, after.amplification)
        level(R.string.tone, before.tone, after.tone)
        level(R.string.ambient_noise_reduction, before.noiseReduction, after.noiseReduction)
        line(label(R.string.conversation_boost), state(before.conversationBoost), state(after.conversationBoost))
        for (index in before.eq.indices) {
            if (before.eq[index] == after.eq[index]) continue
            val name = if (custom) "$side · ${getString(R.string.att_band_number, index + 1)}"
                else getString(R.string.att_eq_side, side, hearingFrequencies[index])
            line(name, number(before.eq[index]), number(after.eq[index]))
        }
    }
    ear(getString(R.string.left), original.left, proposed.left)
    ear(getString(R.string.right), original.right, proposed.right)
    return changes.joinToString("\n\n")
}
