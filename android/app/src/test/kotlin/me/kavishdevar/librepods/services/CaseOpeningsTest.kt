// SPDX-License-Identifier: GPL-3.0-or-later
package me.kavishdevar.librepods.services

import android.app.Application
import android.content.Context
import androidx.core.content.edit
import androidx.test.core.app.ApplicationProvider
import me.kavishdevar.librepods.core.devices.LidReport
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [33, 37])
class CaseOpeningsTest {
    private val prefs = ApplicationProvider.getApplicationContext<Application>()
        .getSharedPreferences("case_history", Context.MODE_PRIVATE)
    private val open = LidReport(true, 7, true, true)
    private var shows = 0
    private var hides = 0
    private var permissions = 0
    private fun observer(address: String = "A", boot: Int? = 5) = CaseOpenings(prefs, boot, address)
    private fun CaseOpenings.update(report: LidReport? = open, enabled: Boolean = true, both: Boolean = true,
                                    allowed: Boolean = true, attached: Boolean = true) {
        observe(report, enabled, both, { permissions++; allowed }, { hides++ }, { shows++; attached })
    }

    @Test fun permissionAndSettingChangesNeverReplayAnEarlierOpening() {
        val seen = observer()
        seen.update(enabled = false)
        seen.update()
        observer().update()
        assertEquals(0, permissions)
        seen.update(open.copy(open = false))
        seen.update(allowed = false)
        seen.update()
        observer().update()
        assertEquals(1, permissions)
        assertEquals(0, shows)
        seen.update(open.copy(counter = 0))
        assertEquals(1, shows)
        assertEquals("5:0", prefs.getString("A", null))
    }

    @Test fun rejectedWindowDoesNotPersistAsShownOrRetryEveryAdvertisement() {
        val seen = observer()
        seen.update(open.copy(counter = 6))
        seen.update(attached = false)
        assertFalse(prefs.contains("A"))
        repeat(500) { seen.update() }
        seen.update(null)
        seen.update()
        assertEquals(2, shows)
        assertEquals(2, permissions)
        observer().update()
        observer().update()
        assertEquals(3, shows)
        assertEquals("5:7", prefs.getString("A", null))
    }

    @Test fun scanGapClosesOnlyThisCardAndARealCloseRearmsAcrossRestart() {
        observer().update()
        observer("B").update()
        val first = observer()
        first.update(null)
        first.update()
        assertEquals(1, hides)
        assertEquals(2, shows)
        first.update(open.copy(open = false))
        assertFalse(prefs.contains("A"))
        assertEquals("5:7", prefs.getString("B", null))
        observer().update()
        observer("B").update()
        assertEquals(3, shows)
    }

    @Test fun onlyEligibleReportsSurviveBootAndPreferenceChecks() {
        val partial = open.copy(leftInCase = false)
        observer().update(partial)
        assertFalse(prefs.contains("A"))
        observer().update(partial, both = false)
        observer().update()
        assertEquals(1, shows)
        observer(boot = 6).update()
        assertEquals(2, shows)
        prefs.edit { putString("A", "6:999") }
        observer(boot = 6).update()
        prefs.edit { putLong("A", 6) }
        observer(boot = 6).update()
        assertEquals(4, shows)
        val untracked = observer(boot = null)
        untracked.update(open.copy(counter = 1))
        untracked.update(open.copy(counter = 1))
        assertEquals(5, shows)
        assertEquals("6:7", prefs.getString("A", null))
    }
}
