package me.kavishdevar.librepods.core.devices

/** A single buds advertisement. Charging case battery status says nothing about the buds. */
data class LidReport(val open: Boolean, val counter: Int, val leftInCase: Boolean, val rightInCase: Boolean) {
    fun eligible(requireBoth: Boolean) = open && if (requireBoth) leftInCase && rightInCase else leftInCase || rightInCase
}

/** A scan gap removes visibility without inventing a close/open transition. */
class LidHistory(restoredCounter: Int? = null) {
    var counter: Int? = restoredCounter?.takeIf { it in 0..7 }
        private set

    fun observe(report: LidReport?, requireBoth: Boolean): Boolean {
        if (report == null) return false
        if (!report.open) {
            counter = null
            return false
        }
        // Persist only openings that qualify. A bud outside the case can interleave
        // an unrelated counter, and a partial report can precede the second bud.
        if (!report.eligible(requireBoth) || report.counter == counter) return false
        counter = report.counter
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

/** Keep omitted components when caching is enabled. A placeholder is never a fresh measurement. */
internal fun Set<Battery>.mergeAacpReadings(updates: Set<Battery>, cacheDisconnected: Boolean): Set<Battery> {
    if (!cacheDisconnected) {
        if (updates.all { it.level in 0..100 }) return updates
        return updates.filterTo(linkedSetOf()) { it.level in 0..100 }
    }
    val byComponent = linkedMapOf<BatteryComponent, Battery>()
    for (old in this) if (old.level in 0..100) byComponent[old.component] = old
    for (reading in updates) {
        val previous = byComponent[reading.component]
        if (previous == null && reading.level !in 0..100) continue
        byComponent[reading.component] = when {
            previous == null || reading.isUsable() -> reading
            // Disconnected buds can still report a real level. Zero is also used for "unavailable".
            reading.status == BatteryStatus.DISCONNECTED && reading.level in 1..100 -> reading
            reading.status == BatteryStatus.DISCONNECTED -> previous.copy(status = BatteryStatus.DISCONNECTED)
            else -> previous
        }
    }
    return byComponent.values.toSet()
}
