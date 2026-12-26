package me.kavishdevar.librepods.presentation.overlays

import android.app.Application
import android.view.inspector.WindowInspector
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import me.kavishdevar.librepods.R
import me.kavishdevar.librepods.core.devices.AirPodsModel
import me.kavishdevar.librepods.core.devices.AirPodsSpecs
import me.kavishdevar.librepods.core.devices.Battery
import me.kavishdevar.librepods.core.devices.BatteryComponent
import me.kavishdevar.librepods.core.devices.BatterySource
import me.kavishdevar.librepods.core.devices.BatteryStatus
import me.kavishdevar.librepods.database.app.AppSettingsEntity
import me.kavishdevar.librepods.presentation.ComposeScreenTest
import me.kavishdevar.librepods.presentation.screens.settings.proxcard.ProximityCardPreview
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [33, 37], qualifiers = "w390dp-h700dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class CardSessionTest : ComposeScreenTest() {
    private val context = ApplicationProvider.getApplicationContext<Application>()
    private val settings = AppSettingsEntity()
    private val window = ProximityCardWindow(context, settings)
    private val spec = AirPodsSpecs.getSpec(AirPodsModel.AIRPODS_PRO_3)
    private val cell = Battery(BatteryComponent.LEFT, 52, BatteryStatus.NOT_CHARGING, BatterySource.AACP, 10L)
    private var connects = 0
    private fun open() = window.show(spec.displayName, setOf(cell), spec, onConnect = { connects++ })
    @Before fun controlAnimations() {
        // Keep the host Activity alive after the floating Compose root detaches.
        renderRaw {}
        compose.mainClock.autoAdvance = false
    }

    private fun advance(ms: Long = 800) = advanceUiBy(ms)

    private fun windowCount() = WindowInspector.getGlobalWindowViews().count { it is ComposeView }

    @Test fun repeatedFastReplacementsReuseOneWindowAndReleaseItAfterExit() {
        val before = windowCount()
        var current = open()
        advance()
        assertEquals(before + 1, windowCount())
        repeat(100) {
            val next = open()
            current.close()
            current.connect()
            current = next
        }
        advance()
        assertEquals(0, connects)
        assertEquals(before + 1, windowCount())
        current.close()
        advance()
        assertEquals(before, windowCount())
    }

    @Test fun oldUpdatesAndCloseCannotReachANewSessionWithTheSameName() {
        val old = open()
        advance()
        old.connect()
        assertEquals(1, connects)
        old.close()
        advance(64)
        val next = open()
        old.connect()
        old.close()
        old.updateBatteries(emptySet())
        old.updateConnectionState(true)
        assertFalse(old.connected)
        assertEquals(setOf(cell), old.batteries)
        advance()
        assertEquals(ProximityCardState.VISIBLE, next.state)
        assertFalse(next.connected)
        assertEquals(setOf(cell), next.batteries)
        next.updateConnectionState(true)
        next.connect()
        assertEquals(1, connects)
        next.updateConnectionState(false)
        next.connect()
        assertEquals(2, connects)
        next.close()
        advance()
        assertEquals(ProximityCardState.CLOSED, next.state)
    }

    @Test fun leavingAPreviewCannotCloseTheReplacementAndPreviewNeverConnectsTheOldDevice() {
        val old = open()
        advance()
        val preview = ProximityCardPreview(window)
        preview.show()
        advance()
        assertEquals(ProximityCardState.CLOSED, old.state)
        val connect = compose.onNodeWithText(context.getString(R.string.connect))
        connect.performClick()
        advance()
        connect.assertDoesNotExist()
        old.connect()
        assertEquals(0, connects)
        val next = open()
        preview.hide()
        advance()
        assertEquals(ProximityCardState.VISIBLE, next.state)
        connect.performClick()
        advance()
        assertEquals(1, connects)
        next.close()
        advance()
    }

    @Test fun reattachingTheOverlayPreservesOnlyALiveSession() {
        val before = windowCount()
        val session = open()
        advance()
        window.updateContext(context.createConfigurationContext(context.resources.configuration))
        advance()
        assertEquals(ProximityCardState.VISIBLE, session.state)
        session.updateBatteries(emptySet())
        assertTrue(session.batteries.isEmpty())
        session.connect()
        assertEquals(1, connects)
        session.close()
        window.updateContext(context)
        advance()
        session.connect()
        assertEquals(1, connects)
        open().close()
        advance()
        assertEquals(before, windowCount())
    }
}
