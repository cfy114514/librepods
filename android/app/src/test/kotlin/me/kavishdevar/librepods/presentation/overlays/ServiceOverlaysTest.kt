package me.kavishdevar.librepods.presentation.overlays

import android.app.Application
import android.content.Context
import android.content.ContextWrapper
import android.view.inspector.WindowInspector
import androidx.compose.ui.platform.ComposeView
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import me.kavishdevar.librepods.core.devices.AirPodsModel
import me.kavishdevar.librepods.core.devices.AirPodsSpecs
import me.kavishdevar.librepods.database.app.AppSettingsEntity
import me.kavishdevar.librepods.presentation.ComposeScreenTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [33, 37], qualifiers = "w390dp-h700dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ServiceOverlaysTest : ComposeScreenTest() {
    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val main = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val settings = MutableStateFlow(AppSettingsEntity())
    private val access = MutableStateFlow<Context?>(null)

    @After fun cancelScope() = main.cancel()

    private class CountingContext(base: Context) : ContextWrapper(base) {
        var requests = 0
        override fun getSystemService(name: String): Any? {
            if (name == WINDOW_SERVICE) requests++
            return super.getSystemService(name)
        }
    }

    @Test fun onlyRequestedWindowsAcquireAndFollowTheCurrentContext() {
        val fallback = CountingContext(app)
        val current = CountingContext(app)
        val windows = ServiceOverlays(main, fallback, access, settings)
        access.value = current
        assertEquals(0, fallback.requests)
        assertEquals(0, current.requests)
        assertSame(windows.card, windows.card)
        assertEquals(1, current.requests)

        access.value = null
        assertEquals(1, fallback.requests)
        assertSame(windows.island, windows.island)
        assertEquals(2, fallback.requests)
        access.value = current
        assertEquals(3, current.requests)

        main.cancel()
        access.value = null
        assertEquals(2, fallback.requests)
        assertEquals(0, access.subscriptionCount.value)
        assertEquals(0, settings.subscriptionCount.value)
    }

    private fun windowCount() = WindowInspector.getGlobalWindowViews().count { it is ComposeView }

    @Test fun lateWindowUsesCurrentSettingsAndStoppingReleasesBothOverlaysWithoutAnimation() {
        renderRaw {}
        compose.mainClock.autoAdvance = false
        val before = windowCount()
        val windows = ServiceOverlays(main, app, access, settings)
        val spec = AirPodsSpecs.getSpec(AirPodsModel.AIRPODS_PRO_3)
        var connects = 0
        val card = windows.card.show(spec.displayName, emptySet(), spec, onConnect = { connects++ })
        val initial = settings.value
        settings.value = initial.copy(islandSettings = initial.islandSettings.copy(enableExpanded = false))
        val island = windows.island
        island.show(session = 12L, keepOpen = true)
        advanceUiBy(800)
        assertEquals(IslandState.COMPACT, island.islandState)
        assertTrue(island.isVisible)
        assertEquals(before + 2, windowCount())

        settings.value = initial.copy(islandSettings = initial.islandSettings.copy(enableExpanded = true))
        island.show(session = 13L, keepOpen = true)
        assertEquals(IslandState.EXPANDED, island.islandState)
        card.connect()
        assertEquals(1, connects)
        island.close()
        main.cancel()
        card.connect()
        assertEquals(1, connects)
        assertEquals(ProximityCardState.CLOSED, card.state)
        assertFalse(island.isVisible)
        advanceUiBy(64)
        assertEquals(before, windowCount())
    }
}
