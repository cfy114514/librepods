package me.kavishdevar.librepods.presentation.overlays

import android.app.Application
import androidx.compose.ui.test.*
import androidx.test.core.app.ApplicationProvider
import me.kavishdevar.librepods.R
import me.kavishdevar.librepods.core.bluetooth.MacAddress
import me.kavishdevar.librepods.core.bluetooth.aacp.types.ControlCommandIdentifier
import me.kavishdevar.librepods.core.devices.AirPodsModel
import me.kavishdevar.librepods.core.devices.AppleMetadata
import me.kavishdevar.librepods.core.devices.AppleState
import me.kavishdevar.librepods.core.devices.Battery
import me.kavishdevar.librepods.core.devices.BatteryComponent
import me.kavishdevar.librepods.core.devices.BatterySource
import me.kavishdevar.librepods.core.devices.BatteryStatus
import me.kavishdevar.librepods.data.app.DesignSystem
import me.kavishdevar.librepods.data.app.IslandSettings
import me.kavishdevar.librepods.database.app.AppSettingsEntity
import me.kavishdevar.librepods.presentation.ComposeScreenTest
import me.kavishdevar.librepods.presentation.overlays.ConnectionIsland.Event
import org.junit.After
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [33, 37], qualifiers = "w390dp-h800dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ConnectionIslandTest : ComposeScreenTest() {
    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val defaults = IslandSettings.adaptive()
    private val window = IslandWindow(app, AppSettingsEntity(islandSettings = defaults))

    private val a = MacAddress("01:23:45:67:89:AB")
    private val b = MacAddress("01:23:45:67:89:CD")
    private var allowed = true
    private var accesses = 0
    private val announcements = ConnectionIsland({ accesses++; window }, { allowed }, {})
    private val sent = mutableListOf<Pair<Long, Int>>()

    private fun report(
        address: MacAddress = a, session: Long = 1, charge: Int? = 76, mode: Int? = null,
        event: Event = Event.CONNECTION
    ) {
        val name = if (address == a) "Studio" else "Commuter"
        val metadata = AppleMetadata(name, AirPodsModel.AIRPODS_PRO_2_USBC)
        val bud = Battery(BatteryComponent.RIGHT, charge ?: 76,
            if (charge != null) BatteryStatus.NOT_CHARGING else BatteryStatus.DISCONNECTED, BatterySource.AACP, 1)
        val case = Battery(BatteryComponent.CASE, 94, BatteryStatus.CHARGING, BatterySource.AACP, 1)
        val state = AppleState(battery = setOf(bud, case), controlStates = if (mode == null) emptyMap()
            else mapOf(ControlCommandIdentifier.LISTENING_MODE to byteArrayOf(mode.toByte())))
        announcements.refresh(address, session, metadata, state, event) { _, value -> sent += session to value }
    }

    private fun charge(value: String) = compose.onNodeWithContentDescription(value, useUnmergedTree = true)

    @After fun finish() = window.dispose()

    @Test fun waitingForOneLiveReadingNeverClaimsTheCaseOrStaleChargeBelongsToABud() {
        renderRaw {}
        compose.mainClock.autoAdvance = false
        report(charge = null)
        report(event = Event.UPDATE)
        allowed = false
        report()
        assertEquals(0, accesses)
        allowed = true
        report()
        advanceUiBy(600)
        charge("76%").assertIsDisplayed()
        report(charge = null)
        advanceUiBy(400)
        charge("76%").assertDoesNotExist()
        charge("94%").assertDoesNotExist()
        charge(app.getString(R.string.widget_unknown)).assertIsDisplayed()
        compose.onNodeWithText("—", useUnmergedTree = true).assertIsDisplayed()
        report(charge = 0)
        advanceUiBy(400)
        charge("0%").assertIsDisplayed()
        compose.onNodeWithText("0", useUnmergedTree = true).assertIsDisplayed()
    }

    @Test fun theOtherPairCannotRepaintDismissOrReopenAnAnnouncement() {
        renderRaw {}
        compose.mainClock.autoAdvance = false
        report()
        advanceUiBy(600)
        report(b, 2, charge = 56)
        advanceUiBy(600)
        repeat(500) { report(charge = it % 101) }
        announcements.forget(a)
        advanceUiBy(400)
        compose.onNodeWithText("Commuter").assertIsDisplayed()
        charge("56%").assertIsDisplayed()
        window.close()
        advanceUiBy(800)
        repeat(100) { report(b, 2, charge = 10) }
        assertFalse(window.isVisible)
        report(b, 3, charge = 42)
        advanceUiBy(600)
        charge("42%").assertIsDisplayed()
        announcements.clear()
        advanceUiBy(800)
        assertFalse(window.isVisible)
    }

    @Test fun aNewControlSessionClearsThePreviousReadingAndBindsItsOwnControls() {
        renderRaw {}
        compose.mainClock.autoAdvance = false
        window.updateSettings(AppSettingsEntity(designSystem = DesignSystem.Apple,
            islandSettings = defaults.copy(showListeningModeControl = true)))
        fun mode(resource: Int) = compose.onNodeWithContentDescription(app.getString(resource), useUnmergedTree = true)
        report()
        advanceUiBy(600)
        mode(R.string.transparency).assertIsNotSelected()
        mode(R.string.noise_cancellation).assertIsNotSelected()
        report(mode = 3)
        advanceUiBy(400)
        mode(R.string.transparency).assertIsSelected()
        report(session = 2, charge = null)
        assertEquals(IslandState.CLOSE, window.islandState)
        report(session = 2, charge = 63, mode = 2)
        advanceUiBy(600)
        charge("63%").assertIsDisplayed()
        mode(R.string.noise_cancellation).assertIsSelected()
        mode(R.string.transparency).performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick)
        assertEquals(listOf(2L to 3), sent)
    }

    @Test fun onlyAnAutomaticallyHiddenPersistentIslandReturnsWhenWornAgain() {
        renderRaw {}
        compose.mainClock.autoAdvance = false
        window.updateSettings(AppSettingsEntity(islandSettings = defaults.copy(keepCompactVisible = true)))
        report()
        advanceUiBy(600)
        window.changeState(IslandState.COMPACT)
        advanceUiBy(500)
        announcements.removed(a)
        report(charge = 67)
        advanceUiBy(600)
        assertFalse(window.isVisible)
        report(charge = 43, event = Event.INSERTED)
        advanceUiBy(500)
        assertEquals(IslandState.COMPACT, window.islandState)
        charge("43%").assertIsDisplayed()

        window.close()
        announcements.removed(a)
        report(event = Event.INSERTED)
        advanceUiBy(700)
        assertFalse(window.isVisible)
    }

    @Test fun reinsertionDoesNotReplaceAnotherPairOrUndoASettingsChange() {
        renderRaw {}
        compose.mainClock.autoAdvance = false
        window.updateSettings(AppSettingsEntity(islandSettings = defaults.copy(keepCompactVisible = true)))
        report()
        advanceUiBy(600)
        announcements.removed(a)
        report(b, 2, charge = 51)
        advanceUiBy(600)
        report(event = Event.INSERTED)
        advanceUiBy(600)
        compose.onNodeWithText("Commuter").assertIsDisplayed()
        charge("51%").assertIsDisplayed()
        announcements.removed(b)
        window.updateSettings(AppSettingsEntity(islandSettings = defaults))
        report(b, 2, event = Event.INSERTED)
        advanceUiBy(600)
        assertFalse(window.isVisible)
    }

    @Test fun bothStylesDisplayADashForUnavailablePower() {
        renderRaw {}
        compose.mainClock.autoAdvance = false
        window.show(name = "Studio", session = 1, batteryLevel = -1, keepOpen = true)
        for (material in listOf(true, false)) {
            window.updateSettings(AppSettingsEntity(islandSettings = defaults.copy(useMaterialStyle = material)))
            advanceUiBy(600)
            compose.onNodeWithContentDescription(app.getString(R.string.widget_unknown), useUnmergedTree = true)
                .assertIsDisplayed()
            compose.onNodeWithText("—", useUnmergedTree = true).assertIsDisplayed()
            compose.onNodeWithText("-1", useUnmergedTree = true).assertDoesNotExist()
        }
    }
}
