package me.kavishdevar.librepods.presentation.screens.settings

import android.app.Application
import android.view.inspector.WindowInspector
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import me.kavishdevar.librepods.R
import me.kavishdevar.librepods.data.app.DesignSystem
import me.kavishdevar.librepods.data.app.ProximityCardSettings
import me.kavishdevar.librepods.database.app.AppSettingsEntity
import me.kavishdevar.librepods.presentation.ComposeScreenTest
import me.kavishdevar.librepods.presentation.assertReadableText
import me.kavishdevar.librepods.presentation.navigation.LocalIsCurrentEntry
import me.kavishdevar.librepods.presentation.overlays.ProximityCardState
import me.kavishdevar.librepods.presentation.overlays.ProximityCardWindow
import me.kavishdevar.librepods.presentation.screens.settings.proxcard.CardEditor
import me.kavishdevar.librepods.presentation.screens.settings.proxcard.ProximityCardPreview
import me.kavishdevar.librepods.presentation.screens.settings.proxcard.rememberProximityCardPreview
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowSettings

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [33, 37], qualifiers = "w390dp-h800dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class OverlayEditorTest : ComposeScreenTest() {
    private val window = ProximityCardWindow(ApplicationProvider.getApplicationContext(), AppSettingsEntity())
    private val preview = ProximityCardPreview(window)
    private var stored by mutableStateOf(ProximityCardSettings())
    private var editing by mutableStateOf(true)
    private val writes = mutableListOf<ProximityCardSettings>()
    private val progress get() = compose.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsActions.SetProgress))
    private fun adjust(index: Int) = checkNotNull(progress[index].fetchSemanticsNode()
        .config[SemanticsActions.SetProgress].action)
    private fun current(index: Int) = progress[index].fetchSemanticsNode()
        .config[SemanticsProperties.ProgressBarRangeInfo].current

    private fun show(
        geometry: Boolean, design: DesignSystem = DesignSystem.Material, font: Float = 1f, granted: Boolean = false
    ) {
        ShadowSettings.setCanDrawOverlays(granted)
        render(design, font) {
            if (editing) CardEditor(stored, geometry, preview, null) { next ->
                stored = next
                writes.add(next)
                window.updateSettings(AppSettingsEntity(proximityCardSettings = next))
            }
        }
    }

    @Test fun withoutOverlayPermissionPreviewIsInertAndOnlyTheEditorHasActions() {
        show(geometry = true)
        row(R.string.overlay_sample).assertIsDisplayed().assertReadableText()
        row(R.string.permission_overlay).assertIsDisplayed()
        row(R.string.connect).assertDoesNotExist()
        row(R.string.overlay_center_on_tablet).performScrollTo().assertIsOn()
        assertEquals(0, writes.size)
        assertEquals(0, WindowInspector.getGlobalWindowViews().count { it is ComposeView })
        snapshot("overlay-placement")
    }

    @Test fun rapidEditsCoalesceAndClosingBeforeDebouncePersistsAllTouchedFields() {
        show(geometry = true)
        compose.mainClock.autoAdvance = false
        val width = adjust(0)
        val height = adjust(1)
        compose.runOnIdle {
            repeat(240) { width(810f + it) }
            height(960f)
        }
        advanceUiBy(48)
        assertEquals(1049f, current(0), 1f)
        assertEquals(960f, current(1), 1f)
        assertTrue(writes.isEmpty())
        compose.runOnIdle { editing = false }
        advanceUiBy(320)
        assertEquals(1, writes.size)
        assertEquals(1049f, stored.width, 1f)
        assertEquals(960f, stored.height, 1f)
    }

    @Test fun resettingAppearanceKeepsGeometryAndDropsStalePendingValues() {
        stored = stored.copy(height = 1000f, borderWidth = 2f, useMaterialStyle = true)
        show(geometry = false)
        val opacity = adjust(0)
        progress[2].assertIsNotEnabled()
        row(R.string.reset).performScrollTo()
        compose.mainClock.autoAdvance = false
        compose.runOnIdle { opacity(0.35f) }
        row(R.string.reset).performClick()
        advanceUiBy(320)
        assertEquals(listOf(ProximityCardSettings(height = 1000f)), writes)
    }

    @Test fun fullSizeCardPreviewLeavesAnExistingRealLidSessionIntact() {
        ShadowSettings.setCanDrawOverlays(true)
        render {
            CompositionLocalProvider(LocalIsCurrentEntry provides true) {
                if (editing) CardEditor(stored, true, rememberProximityCardPreview(AppSettingsEntity()), null) {}
            }
        }
        var connects = 0
        val session = window.show("Existing pair", emptySet(), ProximityCardPreview.spec, onConnect = { connects++ })
        compose.mainClock.autoAdvance = false
        advanceUiBy(500)
        row(R.string.show_prox_card).performClick()
        advanceUiBy(500)
        assertEquals(2, WindowInspector.getGlobalWindowViews().count { it is ComposeView })
        compose.runOnIdle { editing = false }
        advanceUiBy(480)
        assertEquals(1, WindowInspector.getGlobalWindowViews().count { it is ComposeView })
        assertEquals(ProximityCardState.VISIBLE, session.state)
        row(R.string.connect).performClick()
        assertEquals(1, connects)
        session.close()
        advanceUiBy(480)
        assertEquals(0, WindowInspector.getGlobalWindowViews().count { it is ComposeView })
    }

    @Test fun fullSizeSampleIsExplicitAndCanBeDismissedFromThePage() {
        show(geometry = true, granted = true)
        assertTrue(!preview.showing)
        row(R.string.show_prox_card).performClick()
        row(R.string.hide_prox_card).performClick()
        compose.runOnIdle { assertTrue(!preview.showing) }
        assertEquals(0, WindowInspector.getGlobalWindowViews().count { it is ComposeView })
    }

    @Test
    @Config(qualifiers = "de-rDE-w720dp-h280dp-land-xhdpi")
    fun shortWideWindowPutsTheSampleBesideTheControlsAndKeepsResetReachable() {
        show(geometry = false, font = 2f, granted = true)
        val sample = row(R.string.overlay_sample).assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        val action = row(R.string.show_prox_card).assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        assertTrue(sample.right < action.left)
        snapshot("overlay-wide")
        row(R.string.reset).performScrollTo().assertIsDisplayed()
        row(R.string.overlay_sample).assertIsDisplayed()
    }

    @Test
    @Config(qualifiers = "zh-rCN-w360dp-h740dp-night-xhdpi")
    fun appleEditorShowsTheMaterialCardAndSupportsSwitchingBack() {
        stored = stored.copy(useMaterialStyle = true)
        show(geometry = false, design = DesignSystem.Apple, granted = true)
        row(R.string.overlay_material_style).assertIsOn()
        row(R.string.overlay_sample).assertReadableText()
        snapshot("overlay-material-card-zh")
        row(R.string.overlay_material_style).performClick()
        compose.mainClock.autoAdvance = false
        advanceUiBy(400)
        assertEquals(listOf(ProximityCardSettings()), writes)
        snapshot("overlay-apple-card-zh")
    }

    @Test
    @Config(qualifiers = "ar-rEG-ldrtl-w280dp-h540dp-xxhdpi")
    fun narrowRtlWithDoubleFontsDoesNotTrapTheScrollablePanel() {
        show(geometry = false, font = 2f)
        row(R.string.overlay_sample).assertIsDisplayed()
        row(R.string.require_both_buds_in_case).performScrollTo().assertIsDisplayed()
        row(R.string.reset).performScrollTo().assertIsDisplayed()
        row(R.string.overlay_sample).performScrollTo().assertIsDisplayed()
        snapshot("overlay-rtl")
    }
    @Test
    @Config(qualifiers = "w1280dp-h840dp-xlarge-land-mdpi")
    fun tabletCenteringDisablesOnlyTheOffsetAndPreservesItForThePhone() {
        stored = stored.copy(width = 320f, height = 400f, offsetY = 88f)
        show(geometry = true)
        progress[2].assertIsNotEnabled()
        row(R.string.overlay_center_on_tablet).performClick()
        snapshot("overlay-tablet")
        compose.mainClock.autoAdvance = false
        advanceUiBy(320)
        assertEquals(1, writes.size)
        assertTrue(!stored.centerOnTablet)
        assertEquals(88f, stored.offsetY, 0f)
        assertEquals(88f, current(2), 0f)
    }
}
