package me.kavishdevar.librepods.presentation.screens.settings.island

import android.app.Application
import android.view.inspector.WindowInspector
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import me.kavishdevar.librepods.R
import me.kavishdevar.librepods.data.app.DesignSystem
import me.kavishdevar.librepods.data.app.IslandSettings
import me.kavishdevar.librepods.data.app.OverlayBatteryStyle
import me.kavishdevar.librepods.database.app.AppSettingsEntity
import me.kavishdevar.librepods.presentation.ComposeScreenTest
import me.kavishdevar.librepods.presentation.navigation.LocalIsCurrentEntry
import me.kavishdevar.librepods.presentation.overlays.IslandState
import me.kavishdevar.librepods.presentation.overlays.IslandWindow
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
class IslandEditorTest : ComposeScreenTest() {
    private var stored by mutableStateOf(IslandSettings())
    private var editing by mutableStateOf(true)
    private val writes = mutableListOf<IslandSettings>()
    private val destinations = mutableListOf<IslandPage>()
    private val sliders get() = compose.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsActions.SetProgress))
    private fun adjust(index: Int) = checkNotNull(sliders[index].fetchSemanticsNode().config[SemanticsActions.SetProgress].action)
    private fun show(page: IslandPage, design: DesignSystem = DesignSystem.Material, scale: Float = 1f) {
        ShadowSettings.setCanDrawOverlays(true)
        render(design, scale) {
            CompositionLocalProvider(LocalIsCurrentEntry provides true) {
                if (editing) {
                    val settings = AppSettingsEntity(islandSettings = stored)
                    IslandEditor(page, settings, rememberIslandPreview(settings), null, destinations::add) { value ->
                        stored = page.merge(stored, value)
                        writes.add(stored)
                    }
                }
            }
        }
    }

    @Test fun switchingTheDefaultAndLeavingInOneFrameFlushesAndOpensTheIntendedSection() {
        show(IslandPage.Main)
        row(R.string.overlay_sample).assertIsDisplayed()
        snapshot("island-editor-defaults")
        row(R.string.overlay_material_style).performScrollTo().performClick()
        val customize = compose.onAllNodesWithText(host.get().getString(R.string.customize))
        customize[1].performScrollTo().performClick()
        assertEquals(listOf(IslandPage.CompactAppearance), destinations)
        assertEquals(listOf(stored.copy(useMaterialStyle = true)), writes)
    }

    @Test fun fullSizePreviewOwnsItsWindowAndCannotTakeTheRealDevicesCallback() {
        var realTaps = 0
        val live = IslandWindow(ApplicationProvider.getApplicationContext(),
            AppSettingsEntity(islandSettings = stored.copy(expandedOpenAppOnTap = true)))
        show(IslandPage.ExpandedGeometry)
        compose.mainClock.autoAdvance = false
        live.show(name = "Live pair", session = 47L, keepOpen = true, openApp = { realTaps++ })
        advanceUiBy(640)
        val windows = { WindowInspector.getGlobalWindowViews().count { it is ComposeView } }
        assertEquals(1, windows())
        row(R.string.show_island).performClick()
        advanceUiBy(640)
        assertEquals(2, windows())
        assertEquals(0, realTaps)
        compose.runOnIdle { editing = false }
        advanceUiBy(420)
        assertEquals(1, windows())
        assertEquals(IslandState.EXPANDED, live.islandState)
        compose.onNodeWithText("Live pair").performClick()
        assertEquals(1, realTaps)
        live.close()
        advanceUiBy(420)
        assertEquals(0, windows())
    }

    @Test @Config(qualifiers = "zh-rCN-w360dp-h740dp-night-xxhdpi")
    fun compactStyleEditsCanDisablePersistenceAndKeepExpandedPreferences() {
        stored = stored.copy(keepCompactVisible = true, expandedWidth = 900f, expandedOpenAppOnTap = true)
        show(IslandPage.CompactAppearance, DesignSystem.Apple)
        snapshot("island-editor-compact-zh")
        row(R.string.keep_compact_island_visible).performScrollTo().assertIsEnabled().performClick()
        row(R.string.keep_compact_island_visible).assertIsNotEnabled()
        row(R.string.both).performScrollTo().performClick().assertIsSelected()
        compose.mainClock.autoAdvance = false
        advanceUiBy(400)
        assertEquals(IslandSettings(compactBatteryStyle = OverlayBatteryStyle.CIRCLE_TEXT,
            expandedWidth = 900f, expandedOpenAppOnTap = true), stored)
    }

    @Test @Config(qualifiers = "de-rDE-w720dp-h320dp-land-xhdpi")
    fun largeTextMaterialControlsAndAllAppearanceOptionsRemainReachable() {
        stored = stored.copy(useMaterialStyle = true, showListeningModeControl = true)
        show(IslandPage.ExpandedAppearance, scale = 2f)
        row(R.string.overlay_sample).assertIsDisplayed()
        snapshot("island-editor-wide")
        row(R.string.image).performScrollTo().assertIsNotEnabled()
        row(R.string.listening_mode_controls).performScrollTo().assertIsDisplayed()
        row(R.string.both).performScrollTo().assertIsSelected()
        row(R.string.reset).performScrollTo().performClick()
        assertEquals(listOf(IslandSettings(useMaterialStyle = true)), writes)
    }

    @Test @Config(qualifiers = "zh-rCN-w320dp-h690dp-hdpi")
    fun automaticSizeSwitchRetainsManualDimensionsAndLeavesPositionEditable() {
        val original = stored.copy(expandedWidth = 422f, expandedHeight = 165f,
            autoSizeCompact = true, compactWidth = 111f, offsetX = 6f, offsetY = 22f)
        stored = original
        show(IslandPage.ExpandedGeometry, DesignSystem.Apple, 1.6f)
        val automatic = row(R.string.island_auto_size)
        sliders.assertCountEquals(4)
        automatic.performScrollTo().assertIsOff().performClick()
        automatic.assertIsOn()
        sliders.assertCountEquals(2)
        snapshot("island-auto-cover")
        advanceUiBy(400)
        assertEquals(original.copy(autoSizeExpanded = true), stored)
        automatic.performScrollTo().performClick()
        sliders.assertCountEquals(4)
        advanceUiBy(400)
        assertEquals(original, stored)
    }

    @Test fun compactPositionAndSizeAreEditedTogetherWithoutOverwritingExpandedSize() {
        stored = stored.copy(expandedWidth = 700f, compactWidth = 444f)
        show(IslandPage.CompactGeometry)
        val width = adjust(0)
        val height = adjust(1)
        val offset = adjust(2)
        compose.mainClock.autoAdvance = false
        compose.runOnIdle {
            width(516f)
            height(155f)
            offset(-88f)
        }
        advanceUiBy(64)
        assertTrue(writes.isEmpty())
        advanceUiBy(300)
        assertEquals(listOf(IslandSettings(expandedWidth = 700f, compactWidth = 516f,
            compactHeight = 155f, offsetX = -88f)), writes)
        snapshot("island-editor-geometry")
    }
}
