// SPDX-License-Identifier: GPL-3.0-or-later
package me.kavishdevar.librepods.presentation.screens.apple

import androidx.annotation.StringRes
import me.kavishdevar.librepods.R
import me.kavishdevar.librepods.core.bluetooth.ble.BLEManager.ScanStatus
import me.kavishdevar.librepods.core.devices.LidReport
import me.kavishdevar.librepods.presentation.screens.scanMessage

/** A lid report confirms the radio signal only. The window may already have been dismissed. */
@StringRes
internal fun caseGuidance(
    enabled: Boolean,
    allowed: Boolean,
    bluetooth: Boolean,
    scanner: ScanStatus?,
    paired: Boolean,
    requireBoth: Boolean,
    report: LidReport?
): Int? {
    if (!enabled) return null
    if (!allowed) return R.string.permission_overlay_unavailable
    if (bluetooth && scanner != null && !paired) return R.string.case_need_pairing
    scanMessage(bluetooth, scanner)?.let { return it }
    return when {
        report?.eligible(requireBoth) == true -> R.string.case_open_seen
        requireBoth -> R.string.case_test_both
        else -> R.string.case_test_one
    }
}
