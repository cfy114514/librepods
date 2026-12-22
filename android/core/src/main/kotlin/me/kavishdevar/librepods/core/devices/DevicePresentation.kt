package me.kavishdevar.librepods.core.devices

/** A single buds advertisement. Charging case battery status says nothing about the buds. */
data class LidReport(val open: Boolean, val counter: Int, val leftInCase: Boolean, val rightInCase: Boolean) {
    fun eligible(requireBoth: Boolean) = open && if (requireBoth) leftInCase && rightInCase else leftInCase || rightInCase
}

/** A scan gap removes visibility without inventing a close/open transition. */
class LidHistory(restoredCounter: Int? = null) {
    var counter: Int? = restoredCounter?.takeIf { it in 0..7 }
        private set
    private var eligible = counter != null

    fun observe(report: LidReport?, requireBoth: Boolean): Boolean {
        if (report == null) return false
        val next = if (report.open) report.counter else null
        if (next != counter) eligible = false
        counter = next
        if (eligible || !report.eligible(requireBoth)) return false
        eligible = true
        return true
    }
}

fun Battery.isUsable() = level in 0..100 &&
    (status == BatteryStatus.NOT_CHARGING || status == BatteryStatus.CHARGING || status == BatteryStatus.OPTIMIZED_CHARGING)

fun Set<Battery>.listeningLevel(): Int? =
    filter { it.component != BatteryComponent.CASE && it.isUsable() }.minOfOrNull { it.level }

fun Set<Battery>.mergeReadings(updates: Set<Battery>): Set<Battery> {
    val changed = updates.mapTo(mutableSetOf()) { it.component }
    return filterNotTo(mutableSetOf()) { it.component in changed } + updates
}
