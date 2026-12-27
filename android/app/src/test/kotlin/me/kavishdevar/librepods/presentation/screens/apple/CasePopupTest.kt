// SPDX-License-Identifier: GPL-3.0-or-later
package me.kavishdevar.librepods.presentation.screens.apple

import android.app.Application
import android.provider.Settings
import android.view.inspector.WindowInspector
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import me.kavishdevar.librepods.R
import me.kavishdevar.librepods.core.bluetooth.ble.BLEManager.ScanStatus
import me.kavishdevar.librepods.core.devices.AirPodsModel
import me.kavishdevar.librepods.core.devices.AirPodsSpecs
import me.kavishdevar.librepods.core.devices.Battery
import me.kavishdevar.librepods.core.devices.BatteryComponent
import me.kavishdevar.librepods.core.devices.BatterySource
import me.kavishdevar.librepods.core.devices.BatteryStatus
import me.kavishdevar.librepods.core.devices.LidReport
import me.kavishdevar.librepods.data.app.DesignSystem
import me.kavishdevar.librepods.data.app.ProximityCardSettings
import me.kavishdevar.librepods.database.app.AppSettingsEntity
import me.kavishdevar.librepods.presentation.ComposeScreenTest
import me.kavishdevar.librepods.presentation.assertReadableText
import me.kavishdevar.librepods.presentation.navigation.LocalIsCurrentEntry
import me.kavishdevar.librepods.presentation.navigation.Screen
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowSettings

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [33, 37], qualifiers = "vi-w390dp-h800dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class CasePopupTest : ComposeScreenTest() {
    private val left = Battery(BatteryComponent.LEFT, 41, BatteryStatus.CHARGING, BatterySource.BUDS_ADVERT, 0)
    private val levels = setOf(left, left.copy(component = BatteryComponent.RIGHT, level = 79),
        left.copy(component = BatteryComponent.CASE, level = 53))
    private val open = LidReport(true, 3, true, true)
    private var ui by mutableStateOf(OverlayUi(AirPodsModel.AIRPODS_4_ANC, island = true, card = true,
        paired = true, report = null, batteries = levels, settings = AppSettingsEntity()))
    private var connected by mutableStateOf(false)
    private val destinations = mutableListOf<Screen>()
    private val windows get() = WindowInspector.getGlobalWindowViews().count { it is ComposeView }

    private fun show(granted: Boolean, design: DesignSystem = DesignSystem.Material, scale: Float = 1f) {
        ShadowSettings.setCanDrawOverlays(granted)
        render(design, scale) {
            CompositionLocalProvider(LocalIsCurrentEntry provides true) {
                OverlaySettingsScreen(
                    ui, connected, true, ScanStatus.LISTENING, null, { destinations.add(it) },
                    onCardChanged = { ui = ui.copy(card = it) },
                    onIslandChanged = { ui = ui.copy(island = it) }
                )
            }
        }
    }

    @Test fun neverAsksOnEntryAndRechecksWhenReturningFromPermissionSettings() {
        show(granted = false)
        row(R.string.permission_overlay_unavailable).assertIsDisplayed()
        row(R.string.overlay_sample).assertIsDisplayed().assertReadableText()
        row(R.string.connect).assertDoesNotExist()
        assertNull(shadowOf(host.get()).nextStartedActivity)
        assertEquals(0, windows)
        snapshot("case-permission-vi")
        row(R.string.permission_overlay).performClick()
        val intent = shadowOf(host.get()).nextStartedActivity
        assertEquals(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, intent.action)
        assertEquals("package:${host.get().packageName}", intent.dataString)
        host.pause()
        ShadowSettings.setCanDrawOverlays(true)
        host.resume()
        row(R.string.show_prox_card).assertIsDisplayed()
        row(R.string.case_test_both).assertIsDisplayed()
        assertEquals(0, windows)
        compose.runOnIdle { ui = ui.copy(report = open) }
        row(R.string.case_open_seen).assertIsDisplayed()
        snapshot("case-ready-vi")
        host.pause()
        ShadowSettings.setCanDrawOverlays(false)
        host.resume()
        row(R.string.permission_overlay).assertIsDisplayed()
        assertEquals(0, windows)
    }

    @Test
    @Config(qualifiers = "zh-rCN-w360dp-h740dp-night-xhdpi")
    fun actualModelAndBatteryPreviewHasNoConnectActionAndClosesOnModelChange() {
        ui = ui.copy(settings = ui.settings.copy(proximityCardSettings =
            ProximityCardSettings(requireBothBudsInCase = false, useMaterialStyle = true)))
        show(granted = true, design = DesignSystem.Apple)
        row(R.string.case_test_one).assertIsDisplayed()
        snapshot("case-material-zh")
        row(R.string.show_prox_card).performClick()
        val title = host.get().getString(R.string.case_preview, AirPodsSpecs.getSpec(ui.model).name)
        compose.onNodeWithText(title).assertIsDisplayed()
        row(R.string.connect).assertDoesNotExist()
        row(R.string.not_connected).assertIsDisplayed()
        assertEquals(1, windows)
        compose.runOnIdle { connected = true }
        row(R.string.island_connected_text).assertIsDisplayed()
        row(R.string.connect).assertDoesNotExist()
        compose.runOnIdle { ui = ui.copy(model = AirPodsModel.AIRPODS_MAX_2) }
        row(R.string.proximity_card).assertDoesNotExist()
        compose.onNodeWithText(title).assertDoesNotExist()
        assertEquals(0, windows)
    }

    @Test fun maxUsesIslandPermissionOnlyAndNeverPromisesAChargingCase() {
        ui = ui.copy(model = AirPodsModel.AIRPODS_MAX_USBC)
        show(granted = false)
        row(R.string.island_popup).assertIsOn()
        row(R.string.proximity_card).assertDoesNotExist()
        row(R.string.overlay_sample).assertDoesNotExist()
        row(R.string.permission_overlay).assertIsDisplayed()
        row(R.string.island_popup).performClick()
        row(R.string.permission_overlay).assertDoesNotExist()
        row(R.string.island_settings).performClick()
        assertEquals(listOf(Screen.IslandSettings), destinations)
        assertTrue(ui.card)
    }

    @Test
    @Config(qualifiers = "de-rDE-w320dp-h640dp-xhdpi")
    fun unknownModelAndLargeTextKeepBothTogglesAndDirectEditorsReachable() {
        ui = ui.copy(model = AirPodsModel.UNKNOWN, paired = false, batteries = emptySet())
        show(granted = true, scale = 2f)
        row(R.string.case_need_pairing).assertIsDisplayed()
        snapshot("case-missing-de")
        row(R.string.proximity_card).assertIsOn().performClick()
        row(R.string.proximity_card).assertIsOff()
        assertTrue(ui.island)
        row(R.string.case_need_pairing).assertDoesNotExist()
        row(R.string.customize).performScrollTo().performClick()
        row(R.string.size_and_position).performScrollTo().performClick()
        row(R.string.island_popup).performScrollTo().performClick()
        row(R.string.island_popup).assertIsOff()
        row(R.string.island_settings).performScrollTo().performClick()
        row(R.string.more_settings).performScrollTo().performClick()
        assertEquals(listOf(Screen.ProxCardCustomize, Screen.ProxCardSizeAndPosition,
            Screen.IslandSettings, Screen.AppSettings), destinations)
        assertFalse(ui.card)
    }

    @Test fun ignoresBatteryTimestampsButNotLevelsOrLidAndSettingsChanges() {
        assertTrue(ui.sameDisplay(ui.copy(batteries = levels.map { it.copy(timestamp = 123) }.toSet())))
        assertFalse(ui.sameDisplay(ui.copy(batteries = levels.map { it.copy(level = 31) }.toSet())))
        assertFalse(ui.sameDisplay(ui.copy(report = open)))
        assertFalse(ui.sameDisplay(ui.copy(card = false)))
    }
}

class CasePopupGuidanceTest {
    @Test fun guidanceFollowsScanStateAndReportedLidWithoutPromisingAWindow() {
        val open = LidReport(true, 0, true, true)
        fun hint(enabled: Boolean = true, permission: Boolean = true, bluetooth: Boolean = true,
                 scan: ScanStatus? = ScanStatus.LISTENING, paired: Boolean = true,
                 both: Boolean = true, report: LidReport? = open) =
            caseGuidance(enabled, permission, bluetooth, scan, paired, both, report)
        assertNull(hint(enabled = false, permission = false))
        assertEquals(R.string.permission_overlay_unavailable, hint(permission = false))
        assertEquals(R.string.devices_bluetooth_off, hint(bluetooth = false, paired = false))
        assertEquals(R.string.support_service, hint(scan = null, paired = false))
        assertEquals(R.string.case_need_pairing, hint(scan = ScanStatus.STOPPED, paired = false))
        assertEquals(R.string.support_scan_unavailable, hint(scan = ScanStatus.UNAVAILABLE))
        assertEquals(R.string.connection_health_starting, hint(scan = ScanStatus.STARTING))
        assertEquals(R.string.support_scan_retry, hint(scan = ScanStatus.RETRYING))
        assertEquals(R.string.nearby_paused, hint(scan = ScanStatus.PAUSED))
        for (both in listOf(true, false)) {
            val instruction = if (both) R.string.case_test_both else R.string.case_test_one
            assertEquals(instruction, hint(both = both, report = null))
            for (flags in 0..7) {
                val report = LidReport(flags and 4 != 0, 5, flags and 2 != 0, flags and 1 != 0)
                val eligible = if (both) flags == 7 else flags in 5..7
                assertEquals(if (eligible) R.string.case_open_seen else instruction, hint(both = both, report = report))
            }
        }
    }
}
