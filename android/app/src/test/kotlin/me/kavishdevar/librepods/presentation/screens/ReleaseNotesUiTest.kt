package me.kavishdevar.librepods.presentation.screens

import android.app.Application
import android.os.Build
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeRight
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.navigation3.runtime.NavBackStack
import me.kavishdevar.librepods.R
import me.kavishdevar.librepods.data.app.DesignSystem
import me.kavishdevar.librepods.data.updates.currentRelease
import me.kavishdevar.librepods.presentation.ComposeScreenTest
import me.kavishdevar.librepods.presentation.assertReadableText
import me.kavishdevar.librepods.presentation.components.common.AppInfoCard
import me.kavishdevar.librepods.presentation.navigation.Screen
import me.kavishdevar.librepods.presentation.navigation.ScreenNavDisplay
import me.kavishdevar.librepods.presentation.navigation.navigateFrom
import me.kavishdevar.librepods.presentation.screens.apple.ControlsTestRunner
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(ControlsTestRunner::class)
@Config(application = Application::class, sdk = [33, 37], qualifiers = "w390dp-h844dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ReleaseNotesUiTest : ComposeScreenTest() {
    private val stack = NavBackStack<Screen>(Screen.DeviceList)
    private var pending by mutableStateOf(true)
    private var acknowledged = 0

    private fun show(design: DesignSystem = DesignSystem.Material) {
        fun acknowledge() {
            pending = false
            acknowledged++
        }
        render(design) {
            ScreenNavDisplay(stack, swipeEnabled = true) { page, back ->
                val open = {
                    if (stack.navigateFrom(page, Screen.ReleaseNotes) && pending) acknowledge()
                }
                when (page) {
                    Screen.DeviceList -> DeviceListContent(
                        emptyList(), false, false, null, false, {},
                        { stack.navigateFrom(page, Screen.AppSettings) }, {}, {}, { _, _, _ -> }, {},
                        releaseNotice = if (!pending) null else { { ReleaseNotice(open, ::acknowledge) } }
                    )
                    Screen.AppSettings -> AppInfoCard(open)
                    Screen.ReleaseNotes -> ReleaseNotesScreen(back)
                    else -> error("Unexpected destination $page")
                }
            }
        }
    }

    private fun icon(label: Int) = compose.onNodeWithContentDescription(host.get().getString(label))

    @Test @Config(qualifiers = "zh-rCN-w390dp-h844dp-xxhdpi")
    fun readingAnUpdateLeavesTheDeviceListAsTheBackDestination() {
        show()
        compose.onNodeWithText(currentRelease).assertIsDisplayed()
        snapshot("release-offer")
        row(R.string.what_s_new).performClick()
        row(R.string.stem_repeat_title).assertIsDisplayed()
        snapshot("release-overview")
        assertFalse(stack.navigateFrom(Screen.DeviceList, Screen.AppSettings))
        assertFalse(stack.navigateFrom(Screen.ReleaseNotes, Screen.ReleaseNotes))
        icon(R.string.back).performClick()
        row(R.string.what_s_new).assertDoesNotExist()
        assertEquals(listOf(Screen.DeviceList), stack.toList())
        assertEquals(1, acknowledged)
    }

    @Test @Config(qualifiers = "de-w320dp-h580dp-night-xhdpi", fontScale = 2f)
    fun dismissDoesNotNavigateAndManualReadingKeepsSettingsOnSwipeBack() {
        show(DesignSystem.Apple)
        snapshot("release-offer-large")
        icon(R.string.release_dismiss).assertHeightIsAtLeast(48.dp).assertWidthIsAtLeast(48.dp).performClick()
        row(R.string.what_s_new).assertDoesNotExist()
        assertEquals(listOf(Screen.DeviceList), stack.toList())
        icon(R.string.settings).performClick()
        row(R.string.what_s_new).performClick()
        compose.onNodeWithText(currentRelease).assertIsDisplayed()
        snapshot("release-overview-large")
        val highlights = buildList {
            add(R.string.release_stem)
            add(R.string.listening_shortcut_description)
            add(R.string.release_conversation)
            add(R.string.release_max)
            if (Build.VERSION.SDK_INT >= 37) add(R.string.release_audio_control)
            add(R.string.release_app_language)
            add(R.string.release_wide)
        }
        for (label in highlights) {
            compose.onNode(hasScrollToIndexAction()).performScrollToNode(hasText(host.get().getString(label)))
            row(label).assertIsDisplayed()
        }
        snapshot("release-end-large")
        compose.onRoot().performTouchInput { swipeRight(durationMillis = 700) }
        row(R.string.version).assertIsDisplayed()
        assertEquals(listOf(Screen.DeviceList, Screen.AppSettings), stack.toList())
        assertEquals(1, acknowledged)
    }

    @Test @Config(qualifiers = "ar-ldrtl-w760dp-h560dp-night-xhdpi")
    fun wideScreenKeepsTheReleaseReadableInTheDark() {
        var direction by mutableStateOf(LayoutDirection.Rtl)
        render(DesignSystem.Apple) {
            CompositionLocalProvider(LocalLayoutDirection provides direction) { ReleaseNotesScreen {} }
        }
        snapshot("release-wide-dark")
        row(R.string.release_stem).assertReadableText()
        compose.onNodeWithText(currentRelease).assertReadableText()
        // Semantics return logical order even if leading digits are drawn at the end.
        fun versionImage() = compose.onNodeWithText(currentRelease).captureToImage().asAndroidBitmap()
        val rtl = versionImage()
        compose.runOnIdle { direction = LayoutDirection.Ltr }
        val ltr = versionImage()
        assertTrue("The version was visually reordered in RTL", rtl.sameAs(ltr))
        rtl.recycle()
        ltr.recycle()
    }

    @Test fun aboutCanReopenHighlightsEvenIfTheUpdateNoticeWasDismissed() {
        var opens = 0
        render { AppInfoCard { opens++ } }
        row(R.string.what_s_new).assertIsDisplayed().performClick()
        assertEquals(1, opens)
    }

    @Test fun unsupportedDeviceInfoDoesNotOfferAnUnavailableAction() {
        render { AppInfoCard() }
        row(R.string.what_s_new).assertDoesNotExist()
    }
}
