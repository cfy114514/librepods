package me.kavishdevar.librepods.presentation.screens.apple

import android.app.Application
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.*
import me.kavishdevar.librepods.R
import me.kavishdevar.librepods.data.ListeningShortcut
import me.kavishdevar.librepods.data.app.DesignSystem
import me.kavishdevar.librepods.presentation.ComposeScreenTest
import me.kavishdevar.librepods.presentation.components.apple.ListeningShortcutPicker
import me.kavishdevar.librepods.presentation.components.apple.ListeningShortcutSettings
import me.kavishdevar.librepods.presentation.widgets.listeningLabel
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [33, 37], qualifiers = "w390dp-h840dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ListeningShortcutUiTest : ComposeScreenTest() {
    private fun pair(option: ListeningShortcut) = with(host.get()) {
        compose.onNodeWithText(getString(
            R.string.listening_shortcut_pair, getString(listeningLabel(option.first)), getString(listeningLabel(option.second))
        ))
    }

    @Test fun settingAPairDoesNotRequestPinning() = checkPicker(DesignSystem.Material, 1f)

    @Test @Config(qualifiers = "zh-rCN-w320dp-h568dp-night-hdpi")
    fun narrowLargeTypeCanSelectAndPinInAppleTheme() = checkPicker(DesignSystem.Apple, 1.6f)

    private fun checkPicker(design: DesignSystem, fontScale: Float) {
        val saved = mutableStateOf(ListeningShortcut.CANCELLATION_TRANSPARENCY)
        val changes = mutableListOf<ListeningShortcut>()
        var pins = 0
        var closed = 0
        render(design, fontScale) {
            ListeningShortcutPicker(
                choices = ListeningShortcut.entries,
                selected = saved.value,
                select = { changes += it; saved.value = it },
                pin = { pins++ },
                close = { closed++ }
            )
        }
        pair(saved.value).assertIsSelected()
        snapshot("mode-picker-$design")
        for (option in ListeningShortcut.entries) {
            pair(option).performScrollTo().assertIsDisplayed().performClick()
            pair(option).assertIsSelected()
        }
        compose.runOnIdle {
            assertEquals(ListeningShortcut.entries.drop(1), changes)
            assertEquals(0, pins)
        }
        row(R.string.listening_shortcut_pin).performScrollTo().assertIsDisplayed().performClick()
        row(R.string.scene_close).performScrollTo().assertIsDisplayed().performClick()
        compose.runOnIdle {
            assertEquals(1, pins)
            assertEquals(1, closed)
        }
    }

    @Test fun unsupportedSavedModesRequireADeliberateNewSelection() {
        val selected = mutableStateOf(ListeningShortcut.CANCELLATION_ADAPTIVE)
        val modes = mutableStateOf(listOf(2, 3))
        render {
            ListeningShortcutSettings(modes.value, selected.value) { selected.value = it }
        }
        row(R.string.listening_shortcut_unavailable).performClick()
        row(R.string.listening_shortcut_pin).assertIsNotEnabled()
        pair(ListeningShortcut.CANCELLATION_ADAPTIVE).assertDoesNotExist()
        pair(ListeningShortcut.CANCELLATION_TRANSPARENCY).performClick()
        row(R.string.listening_shortcut_pin).assertIsEnabled()
        row(R.string.scene_close).performClick()
        pair(ListeningShortcut.CANCELLATION_TRANSPARENCY).assertIsDisplayed()
        compose.runOnIdle { modes.value = emptyList() }
        row(R.string.listening_shortcut_title).assertDoesNotExist()
    }
}
