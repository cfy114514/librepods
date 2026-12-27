package me.kavishdevar.librepods.presentation.screens.onboarding

import android.Manifest
import android.app.Application
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import androidx.compose.ui.unit.width
import me.kavishdevar.librepods.R
import me.kavishdevar.librepods.presentation.ComposeScreenTest
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [33, 37])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class OnboardingUiTest : ComposeScreenTest() {
    @Test @Config(sdk = [37], qualifiers = "w390dp-h780dp-hdpi")
    fun compatiblePhoneNeverShowsAWrongWarningBetweenPrivacyAndPermissions() {
        render { OnboardingScreen { fail("Setup continued without confirmation") } }
        compose.onNodeWithContentDescription(host.get().getString(R.string.onboarding_read_privacy)).performClick()
        val consent = compose.scrollPolicyTo(host.get().getString(R.string.i_agree)).assertIsDisplayed()
        val warning = row(R.string.not_supported)

        fun checkTransition() {
            repeat(32) { frame ->
                compose.mainClock.advanceTimeByFrame()
                assertFalse("Compatibility warning appeared at frame $frame", warning.isDisplayed())
            }
        }

        compose.mainClock.autoAdvance = false
        consent.performClick()
        checkTransition()
        row(R.string.permissions).assertIsDisplayed()
        compose.runOnIdle { host.get().onBackPressedDispatcher.onBackPressed() }
        checkTransition()
        consent.assertIsDisplayed()
    }

    @Test @Config(qualifiers = "fr-w360dp-h661dp-hdpi")
    fun longFrenchPolicyHeadingRemainsReadableAtLargeType() = checkWelcome("fr-large", 2f)

    @Test @Config(qualifiers = "zh-rCN-w320dp-h600dp-hdpi")
    fun enlargedWelcomeDoesNotBreakTheProductName() = checkWelcome("large-zh", 1.65f)

    @Test @Config(qualifiers = "w390dp-h840dp-xxhdpi")
    fun portraitWelcomeShowsItsDestination() = checkWelcome("portrait", 1f)

    @Test @Config(qualifiers = "w640dp-h320dp-land-xhdpi")
    fun landscapeHasARouteToThePolicyAtTwiceTheFontSize() = checkWelcome("landscape", 2f)

    @Test @Config(qualifiers = "zh-rTW-w1100dp-h760dp-land-night-mdpi")
    fun wideDarkWelcomeKeepsThePolicyWithinReadingWidth() = checkWelcome("tablet-dark", 1f)

    @Test @Config(qualifiers = "es-w320dp-h560dp-xhdpi")
    fun spanishWelcomeAdaptsToLongGreeting() = checkWelcome("es", 1.65f)

    @Test @Config(qualifiers = "vi-w320dp-h560dp-xhdpi")
    fun vietnameseWelcomeAdaptsToLongGreeting() = checkWelcome("vi", 1.65f)

    @Test @Config(qualifiers = "uk-w390dp-h844dp-night-hdpi")
    fun longPolicyLabelFitsATwoHundredPercentScreen() = checkWelcome("uk", 2f)

    @Test @Config(qualifiers = "de-w640dp-h320dp-land-hdpi")
    fun germanPolicyInCompactLandscape() = checkWelcome("de", 1.6f)

    @Test @Config(qualifiers = "it-w320dp-h560dp-xhdpi")
    fun italianWelcomeFitsCompactScreen() = checkWelcome("it", 1.65f)

    @Test @Config(qualifiers = "ru-w320dp-h560dp-night-xhdpi")
    fun russianWelcomeKeepsPolicyReadable() = checkWelcome("ru", 1.65f)

    @Test @Config(qualifiers = "hi-w320dp-h560dp-xhdpi")
    fun hindiWelcomeKeepsVowelMarksInView() = checkWelcome("hi", 1.65f)

    private fun checkWelcome(name: String, fontScale: Float) {
        render(fontScale = fontScale) {
            OnboardingScreen { fail("Onboarding completed without confirming the policy") }
        }
        val activity = host.get()
        snapshot("welcome-$name")
        val layouts = mutableListOf<TextLayoutResult>()
        compose.onNodeWithText(activity.getString(R.string.app_name)).assertIsDisplayed()
            .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { assertTrue(it(layouts)) }
        val layout = layouts.single()
        val bounds = "size=${layout.size}, paragraph=${layout.multiParagraph.width} × ${layout.multiParagraph.height}, " +
            "line=${layout.getLineLeft(0)}..${layout.getLineRight(0)}, overflow=${layout.hasVisualOverflow}"
        assertEquals(bounds, 1, layout.lineCount)
        assertFalse(bounds, layout.hasVisualOverflow)
        for (label in listOf(R.string.welcome_to_appname, R.string.app_description, R.string.onboarding_read_privacy)) {
            val text = mutableListOf<TextLayoutResult>()
            compose.onNodeWithText(activity.getString(label), useUnmergedTree = true)
                .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { assertTrue(it(text)) }
            val result = text.single()
            val info = "${activity.getString(label)} size=${result.size} " +
                "paragraph=${result.multiParagraph.width}×${result.multiParagraph.height}, " +
                "first=${result.getLineLeft(0)}..${result.getLineRight(0)}"
            assertFalse(info, result.hasVisualOverflow)
            if (label == R.string.onboarding_read_privacy && name in listOf("it", "ru", "hi")) {
                val action = result.layoutInput.text.text
                for (line in 1 until result.lineCount) {
                    val start = result.getLineStart(line)
                    assertTrue("Broken word in $action at $start", action[start - 1].isWhitespace())
                }
            }
        }
        val button = compose.onNodeWithContentDescription(activity.getString(R.string.onboarding_read_privacy))
        button.assertIsDisplayed()
        val visible = button.fetchSemanticsNode().boundsInRoot
        val measured = button.getUnclippedBoundsInRoot()
        val height = with(button.fetchSemanticsNode().layoutInfo.density) { measured.height.toPx() }
        assertEquals("Partially hidden call to action", height, visible.height, 1f)
        assertTrue("Offscreen call to action", measured.bottom <= compose.onRoot().getUnclippedBoundsInRoot().bottom)
        val language = row(R.string.app_language).assertIsDisplayed()
        val languageNode = language.fetchSemanticsNode()
        assertEquals(
            "Language chooser is clipped", languageNode.size.height.toFloat(), languageNode.boundsInRoot.height, 1f
        )
        button.performScrollTo().assertIsDisplayed().performClick()
        compose.waitForIdle()
        snapshot("policy-$name")
        val title = compose.onNodeWithText(activity.getString(R.string.privacy_policy)).assertIsDisplayed()
        val heading = mutableListOf<TextLayoutResult>()
        title.performSemanticsAction(SemanticsActions.GetTextLayoutResult) { assertTrue(it(heading)) }
        assertFalse("Policy heading is clipped", heading.single().hasVisualOverflow)
        assertTrue("Reading column is too wide", title.getUnclippedBoundsInRoot().width <= 660.dp)
        compose.scrollPolicyTo(activity.getString(R.string.i_agree)).assertIsDisplayed()
    }

    @Test @Config(qualifiers = "zh-rCN-w320dp-h536dp-hdpi")
    fun requiredAccessKeepsContinueInReachWithoutGrantingExtras() = checkAccess("large-zh", 1.65f)

    @Test @Config(qualifiers = "w640dp-h268dp-land-night-xhdpi")
    fun largeTypeAndShortWindowsKeepContinueInReach() = checkAccess("short-dark", 2f)

    @Test @Config(qualifiers = "w393dp-h855dp-xxhdpi")
    fun requiredAccessHasAPrimaryActionOfItsOwn() = checkAccess("portrait", 1f)

    @Test @Config(qualifiers = "uk-w320dp-h560dp-xhdpi")
    fun longPermissionLabelsRemainReachable() = checkAccess("uk", 2f)

    @Test @Config(qualifiers = "fr-w320dp-h548dp-hdpi")
    fun frenchPermissionActionsStayOnOneLine() = checkAccess("fr", 2f)

    private fun checkAccess(name: String, fontScale: Float) {
        val app = shadowOf(RuntimeEnvironment.getApplication())
        app.grantPermissions(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT)
        app.denyPermissions(Manifest.permission.POST_NOTIFICATIONS, Manifest.permission.READ_PHONE_STATE)
        var advanced = 0
        render(fontScale = fontScale) { PermissionsPage({ fail("Unexpected back") }) { advanced++ } }
        val activity = host.get()
        snapshot("permissions-$name")
        val proceed = compose.onNodeWithContentDescription(activity.getString(R.string.permissions_continue))
        proceed.assertIsDisplayed().assertIsEnabled()
        val text = mutableListOf<TextLayoutResult>()
        compose.onNodeWithText(activity.getString(R.string.permissions_continue), useUnmergedTree = true)
            .assertIsDisplayed().performSemanticsAction(SemanticsActions.GetTextLayoutResult) { assertTrue(it(text)) }
        assertEquals(1, text.single().lineCount)
        assertFalse(text.single().hasVisualOverflow)
        compose.onNodeWithText(activity.getString(R.string.permissions_grant_all)).performScrollTo().assertIsDisplayed()
        snapshot("optional-$name")
        proceed.assertIsDisplayed().performClick()
        compose.runOnIdle {
            assertEquals(1, advanced)
            assertNull(shadowOf(activity).lastRequestedPermission)
            assertNull(shadowOf(activity).nextStartedActivity)
        }
    }
}
