package me.kavishdevar.librepods.presentation.screens.apple

import android.app.Application
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.*
import kotlinx.coroutines.CompletableDeferred
import me.kavishdevar.librepods.R
import me.kavishdevar.librepods.data.StemShortcutCatalog
import me.kavishdevar.librepods.data.StemShortcutOption
import me.kavishdevar.librepods.data.StemShortcutTarget
import me.kavishdevar.librepods.data.app.DesignSystem
import me.kavishdevar.librepods.presentation.ComposeScreenTest
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [33, 37], qualifiers = "w390dp-h840dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ShortcutPickerUiTest : ComposeScreenTest() {
    private val apps = (1..80).map { i ->
        val name = "org.example.player$i"
        StemShortcutOption(StemShortcutTarget.App(name), "Música $i", name)
    }
    private val choices = mutableListOf<StemShortcutTarget>()
    private val index = StemShortcutCatalog(apps)
    private fun input() = compose.onNode(hasSetTextAction())

    @Test fun searchAfterScrollingFiltersTheWholeCatalogAndChecksOnlyTaps() {
        var loads = 0
        val checks = mutableListOf<StemShortcutTarget>()
        render {
            ShortcutPickerContent(
                selected = apps.last().target, load = { loads++; index },
                available = { checks += it; true }, onDismiss = {}, choose = { choices += it }
            )
        }
        compose.onNodeWithText("Música 80").assertIsSelected()
        row(R.string.stem_picker_help).performClick()
        row(R.string.stem_shortcut_behavior).assertIsDisplayed()
        row(R.string.stem_picker_help).performClick()
        snapshot("app-picker-material")
        compose.onNode(hasScrollToIndexAction()).performScrollToIndex(60)
        input().assertIsDisplayed().performTextInput(" MUSICa   player54")
        compose.onNodeWithText("Música 54").assertIsDisplayed()
        input().performTextReplacement("no results")
        row(R.string.stem_shortcut_no_matches).assertIsDisplayed()
        compose.onNodeWithContentDescription(host.get().getString(R.string.clear_text)).performClick()
        compose.onNodeWithText("Música 80").assertIsSelected().assertIsDisplayed()
        input().performTextReplacement("player54")
        compose.onNodeWithText("Música 54").performClick()
        compose.runOnIdle {
            assertEquals(1, loads)
            assertEquals(listOf(apps[53].target), checks)
            assertEquals(checks, choices)
        }
    }

    @Test @Config(qualifiers = "zh-rCN-w320dp-h520dp-night-hdpi")
    fun missingAppKeepsTheOldSelectionAndOffersFreshResults() {
        var count = 0
        render(DesignSystem.Apple, 1.6f) {
            ShortcutPickerContent(
                selected = apps.first().target,
                load = { if (count++ == 0) index else StemShortcutCatalog(listOf(apps.first())) },
                available = { false }, onDismiss = {}, choose = { choices += it }
            )
        }
        snapshot("app-picker-narrow")
        input().performTextInput("player27")
        compose.onNodeWithText("Música 27").performScrollTo().assertIsDisplayed().performClick()
        row(R.string.stem_picker_gone).assertIsDisplayed()
        compose.onNodeWithText("Música 27").assertDoesNotExist()
        snapshot("app-picker-gone")
        input().performTextClearance()
        compose.onNodeWithText("Música 1").performScrollTo().assertIsSelected()
        assertEquals(2, count)
        assertTrue(choices.isEmpty())
    }

    @Test @Config(qualifiers = "w640dp-h264dp-land-xhdpi")
    fun shortWindowCanRecoverFromLoadingFailureAndSecurityException() {
        var attempts = 0
        render {
            ShortcutPickerContent(
                selected = null,
                load = { if (attempts++ == 0) throw SecurityException("Package manager unavailable") else index },
                available = { throw SecurityException("Access revoked") },
                onDismiss = {}, choose = { choices += it }
            )
        }
        row(R.string.stem_shortcut_load_failed).assertIsDisplayed()
        row(R.string.stem_shortcut_no_matches).assertDoesNotExist()
        row(R.string.stem_shortcut_retry).performScrollTo().performClick()
        input().performTextInput("player22")
        compose.onNodeWithText("Música 22").performScrollTo().assertIsDisplayed().performClick()
        row(R.string.stem_picker_gone).assertIsDisplayed()
        assertTrue(choices.isEmpty())
    }

    @Test fun dismissingWhileValidationIsPendingCannotSaveALateResult() {
        val visible = mutableStateOf(true)
        val gate = CompletableDeferred<Boolean>()
        render {
            if (visible.value) ShortcutPickerContent(
                selected = null, load = { index },
                available = { gate.await() }, onDismiss = { visible.value = false },
                choose = { choices += it }
            )
        }
        compose.onNodeWithText("Música 1").performClick()
        row(R.string.stem_picker_checking).assertIsDisplayed()
        compose.onNodeWithText("Música 2").assertIsNotEnabled()
        compose.onNodeWithContentDescription(host.get().getString(R.string.stem_shortcut_cancel)).performClick()
        row(R.string.stem_picker_checking).assertDoesNotExist()
        gate.complete(true)
        compose.runOnIdle { assertTrue(choices.isEmpty()) }
    }
}
