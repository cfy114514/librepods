// SPDX-License-Identifier: GPL-3.0-or-later
package me.kavishdevar.librepods.services

import android.content.SharedPreferences
import androidx.core.content.edit
import me.kavishdevar.librepods.core.devices.LidHistory
import me.kavishdevar.librepods.core.devices.LidReport

/** Main-thread state for one accessory. A missed advertisement is never a close. */
internal class CaseOpenings(
    private val prefs: SharedPreferences,
    private val boot: Int?,
    private val key: String
) {
    private val history = LidHistory(boot?.let {
        val saved = try {
            prefs.getString(key, null)
        } catch (_: ClassCastException) {
            null
        }
        saved?.takeIf { it.startsWith("$boot:") }?.substringAfter(':')?.toIntOrNull()
    })

    fun observe(
        report: LidReport?,
        enabled: Boolean,
        requireBoth: Boolean,
        allowed: () -> Boolean,
        hide: () -> Unit,
        show: () -> Boolean
    ) {
        val previous = history.counter
        val opening = history.observe(report, requireBoth)
        if (!enabled || report?.eligible(requireBoth) != true) hide()

        // Turning a setting or permission on must not replay a prior opening.
        // A rejected window is different. Consume it only for this observer so
        // repeated advertisements do not hammer WindowManager. A fresh service
        // may try the same opening once if the hardware is still reporting it.
        val rejected = opening && enabled && allowed() && !show()
        if (boot == null || history.counter == previous) return
        val counter = history.counter
        prefs.edit {
            if (rejected || counter == null) remove(key) else putString(key, "$boot:$counter")
        }
    }
}
