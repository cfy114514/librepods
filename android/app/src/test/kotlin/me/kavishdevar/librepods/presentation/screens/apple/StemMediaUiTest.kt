package me.kavishdevar.librepods.presentation.screens.apple

import android.os.Build
import android.graphics.Bitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.graphics.asAndroidBitmap
import java.io.File
import android.app.Application
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import me.kavishdevar.librepods.R
import me.kavishdevar.librepods.core.data.StemAction
import me.kavishdevar.librepods.core.devices.AirPodsModel
import me.kavishdevar.librepods.data.StemShortcutSide
import me.kavishdevar.librepods.data.RepeatedPresses
import me.kavishdevar.librepods.data.app.Design
import me.kavishdevar.librepods.data.app.DesignSystem
import me.kavishdevar.librepods.presentation.components.apple.PressAndHoldSettings
import me.kavishdevar.librepods.presentation.components.apple.RepeatedPressEditor
import me.kavishdevar.librepods.presentation.components.apple.RepeatedPressSettings
import me.kavishdevar.librepods.presentation.design.LibrePodsTheme
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [33, 37], qualifiers = "w360dp-h800dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class StemMediaUiTest {
    @get:Rule val compose = createEmptyComposeRule()
    private lateinit var host: ActivityController<ComponentActivity>
    private val media = listOf(
        R.string.stem_media_play_pause to StemAction.PLAY_PAUSE,
        R.string.stem_media_previous to StemAction.PREVIOUS_TRACK,
        R.string.stem_media_next to StemAction.NEXT_TRACK,
        R.string.stem_volume_down to StemAction.VOLUME_DOWN,
        R.string.stem_volume_up to StemAction.VOLUME_UP
    )
    private val bud = mutableStateOf(StemShortcutSide.LEFT)
    private val model = mutableStateOf(AirPodsModel.AIRPODS_PRO_3)
    private val premium = mutableStateOf(true)
    private val selected = mutableStateOf(StemAction.CYCLE_listening_mode_MODES)
    private val writes = mutableListOf<Pair<String, StemAction>>()
    private var picks = 0

    private fun render(design: DesignSystem, content: @Composable () -> Unit) {
        host = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        host.get().setContent { LibrePodsTheme(design = Design(system = design)) { content() } }
        compose.waitForIdle()
    }

    private fun row(label: Int) = compose.onNodeWithText(host.get().getString(label))

    private fun press(label: Int, side: Int) =
        compose.onNodeWithText(host.get().getString(label, host.get().getString(side)))

    private fun actions(design: DesignSystem) = render(design) {
        LongPressActions(
            bud.value, model.value, selected.value, premium.value, "Shortcut",
            onChoose = { side, action ->
                writes.add(side to action)
                selected.value = action
            },
            onPickShortcut = { picks++ }
        )
    }

    @After fun close() {
        if (::host.isInitialized) host.pause().stop().destroy()
    }

    @Test fun materialRoutesActionsOnlyToTheRequestedEar() = select(DesignSystem.Material)

    @Test fun materialDoubleAndTripleAreSavedTogether() = editPresses(DesignSystem.Material)

    @Test
    @Config(qualifiers = "zh-rCN-w360dp-h760dp-xxhdpi")
    fun appleDoubleAndTripleAreSavedTogether() = editPresses(DesignSystem.Apple)

    private fun editPresses(design: DesignSystem) {
        val initial = RepeatedPresses(leftTriple = StemAction.PLAY_PAUSE)
        val records = mutableListOf<RepeatedPresses>()
        render(design) {
            RepeatedPressEditor(AirPodsModel.AIRPODS_4_ANC, initial, onCancel = {}) { records += it }
        }
        row(R.string.stem_repeat_save).assertIsNotEnabled()
        row(R.string.stem_repeat_volume).performClick()
        row(R.string.stem_repeat_volume).assertIsNotEnabled().assertIsSelected()
        row(R.string.stem_volume_down).assertIsDisplayed()
        row(R.string.stem_volume_up).assertIsDisplayed()
        row(R.string.stem_media_play_pause).assertIsDisplayed()
        snapshot("repeated-$design")
        press(R.string.stem_repeat_triple, R.string.right).performScrollTo().performClick()
        row(R.string.stem_media_previous).assertIsSelected()
        snapshot("repeated-picker-$design")
        row(R.string.digital_assistant).performScrollTo().performClick()
        press(R.string.stem_repeat_double, R.string.left).performScrollTo().performClick()
        row(R.string.stem_volume_down).assertIsSelected()
        row(R.string.back).performClick()
        compose.runOnIdle { assertTrue(records.isEmpty()) }
        row(R.string.stem_repeat_save).assertIsEnabled().performClick()
        compose.runOnIdle {
            assertEquals(listOf(RepeatedPresses(StemAction.VOLUME_DOWN, StemAction.VOLUME_UP,
                StemAction.PLAY_PAUSE, StemAction.DIGITAL_ASSISTANT)), records)
        }
    }

    @Test fun cancellingTheDialogDiscardsTheDraftAndResetReturnsToNativeControls() {
        val saved = mutableStateOf(RepeatedPresses())
        var commits = 0
        render(DesignSystem.Material) {
            RepeatedPressSettings(model.value, saved.value) { saved.value = it; commits++ }
        }
        row(R.string.stem_repeat_default).performClick()
        row(R.string.stem_repeat_volume).performClick()
        row(R.string.cancel).performClick()
        row(R.string.stem_repeat_default).assertIsDisplayed().performClick()
        row(R.string.stem_repeat_save).assertIsNotEnabled()
        compose.runOnIdle { assertEquals(0, commits) }
        row(R.string.stem_repeat_volume).performClick()
        row(R.string.stem_repeat_save).performClick()
        row(R.string.stem_repeat_custom).assertIsDisplayed().performClick()
        row(R.string.reset).performScrollTo().performClick()
        row(R.string.stem_repeat_save).performClick()
        compose.runOnIdle {
            assertEquals(RepeatedPresses(), saved.value)
            assertEquals(2, commits)
            model.value = AirPodsModel.AIRPODS_MAX_2
        }
        row(R.string.stem_repeat_title).assertDoesNotExist()
    }

    @Test
    @Config(qualifiers = "zh-rCN-w320dp-h520dp-xxhdpi")
    fun narrowRepeatedPressEditorKeepsTheLastChoiceReachableAtLargeFontScale() {
        val saved = mutableListOf<RepeatedPresses>()
        render(DesignSystem.Apple) {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, fontScale = 1.65f)) {
                RepeatedPressEditor(AirPodsModel.AIRPODS_PRO_3, RepeatedPresses(), onCancel = {}) { saved += it }
            }
        }
        snapshot("repeated-narrow")
        press(R.string.stem_repeat_triple, R.string.right).performScrollTo().assertIsDisplayed().performClick()
        row(R.string.digital_assistant).performScrollTo().assertIsDisplayed().performClick()
        row(R.string.stem_repeat_save).assertIsDisplayed().performClick()
        compose.runOnIdle { assertEquals(StemAction.DIGITAL_ASSISTANT, saved.single().rightTriple) }
    }

    @Test fun headsetAssistantIsAnExplicitPerEarChoice() = headsetAssistant(DesignSystem.Material)

    @Test
    @Config(qualifiers = "zh-rCN-w360dp-h800dp-xxhdpi")
    fun headsetAssistantInAppleDesign() = headsetAssistant(DesignSystem.Apple)

    private fun headsetAssistant(design: DesignSystem) {
        bud.value = StemShortcutSide.RIGHT
        actions(design)
        row(R.string.stem_headset_assistant).assertDoesNotExist()
        row(R.string.digital_assistant).performClick()
        row(R.string.stem_headset_assistant).assertIsEnabled().performClick()
        row(R.string.digital_assistant).assertIsSelected().performClick()
        snapshot("assistant-$design")
        compose.runOnIdle {
            assertEquals(listOf("right" to StemAction.DIGITAL_ASSISTANT, "right" to StemAction.HEADSET_ASSISTANT), writes)
        }
        row(R.string.stem_headset_assistant).performClick()
        compose.runOnIdle { assertEquals("right" to StemAction.DIGITAL_ASSISTANT, writes.last()) }
        row(R.string.listening_mode).performClick()
        row(R.string.stem_headset_assistant).assertDoesNotExist()
    }

    @Test
    @Config(qualifiers = "zh-rCN-w360dp-h800dp-xxhdpi")
    fun appleRoutesActionsOnlyToTheRequestedEar() = select(DesignSystem.Apple)

    private fun snapshot(name: String) {
        System.getenv("LIBREPODS_SCREENSHOT_DIR")?.let { directory ->
            val bitmap = compose.onRoot().captureToImage().asAndroidBitmap()
            try {
                val output = File(directory, "$name-sdk${Build.VERSION.SDK_INT}.png")
                output.parentFile?.mkdirs()
                output.outputStream().use { check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) }
            } finally {
                bitmap.recycle()
            }
        }
    }

    private fun select(design: DesignSystem) {
        actions(design)
        row(R.string.stem_media_scope).assertIsDisplayed()
        snapshot("holds-$design")
        assertTrue(writes.isEmpty())
        for (side in StemShortcutSide.entries) {
            compose.runOnIdle { bud.value = side }
            for ((label, action) in media) {
                row(label).assertIsEnabled().performClick()
                row(label).assertIsSelected()
                compose.runOnIdle { assertEquals(side.id to action, writes.last()) }
            }
        }
        row(R.string.stem_shortcut_custom).performClick()
        compose.runOnIdle {
            assertEquals(1, picks)
            assertEquals(media.size * StemShortcutSide.entries.size, writes.size)
        }
    }

    @Test fun missingEntitlementOrUnidentifiedHardwareCannotEnableMediaCommands() {
        premium.value = false
        actions(DesignSystem.Material)
        for ((label, _) in media) row(label).assertIsNotEnabled()
        row(R.string.listening_mode).assertIsEnabled()
        for (unsupported in listOf(AirPodsModel.UNKNOWN, AirPodsModel.AIRPODS_MAX_USBC)) {
            compose.runOnIdle {
                premium.value = true
                model.value = unsupported
            }
            for ((label, _) in media) row(label).assertIsNotEnabled()
        }
        compose.runOnIdle { assertTrue(writes.isEmpty()) }
    }

    @Test
    @Config(qualifiers = "zh-rTW-w360dp-h800dp-xxhdpi")
    fun parentRowsShowEachAssignmentAndKeepSideNavigation() {
        val opened = mutableListOf<String>()
        render(DesignSystem.Material) {
            PressAndHoldSettings(StemAction.PREVIOUS_TRACK, StemAction.NEXT_TRACK,
                { opened.add("left") }, { opened.add("right") })
        }
        row(R.string.stem_media_previous).assertIsDisplayed().performClick()
        row(R.string.stem_media_next).assertIsDisplayed().performClick()
        compose.runOnIdle { assertEquals(listOf("left", "right"), opened) }
    }
}
