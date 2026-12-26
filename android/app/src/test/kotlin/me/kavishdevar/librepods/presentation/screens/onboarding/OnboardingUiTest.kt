package me.kavishdevar.librepods.presentation.screens.onboarding

import android.app.Application
import android.graphics.Bitmap
import android.os.Build
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import androidx.compose.ui.unit.width
import java.io.File
import me.kavishdevar.librepods.R
import org.junit.After
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [33, 37])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class OnboardingUiTest {
    @get:Rule val compose = createEmptyComposeRule()
    private lateinit var host: ActivityController<ComponentActivity>

    @After fun close() {
        if (::host.isInitialized) host.pause().stop().destroy()
    }

    @Test @Config(qualifiers = "zh-rCN-w320dp-h600dp-hdpi")
    fun enlargedWelcomeDoesNotBreakTheProductName() = checkWelcome("large-zh", 1.65f)

    @Test @Config(qualifiers = "w390dp-h840dp-xxhdpi")
    fun portraitWelcomeShowsItsDestination() = checkWelcome("portrait", 1f)

    @Test @Config(qualifiers = "w640dp-h320dp-land-xhdpi")
    fun landscapeHasARouteToThePolicyAtTwiceTheFontSize() = checkWelcome("landscape", 2f)

    @Test @Config(qualifiers = "zh-rTW-w1100dp-h760dp-land-night-mdpi")
    fun wideDarkWelcomeKeepsThePolicyWithinReadingWidth() = checkWelcome("tablet-dark", 1f)

    private fun checkWelcome(name: String, fontScale: Float) {
        host = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        val activity = host.get()
        activity.setContent {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, fontScale)) {
                OnboardingScreen { fail("Onboarding completed without confirming the policy") }
            }
        }
        compose.waitForIdle()
        snapshot("welcome-$name")
        val layouts = mutableListOf<TextLayoutResult>()
        compose.onNodeWithText(activity.getString(R.string.app_name)).assertIsDisplayed()
            .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { assertTrue(it(layouts)) }
        val layout = layouts.single()
        val bounds = "size=${layout.size}, paragraph=${layout.multiParagraph.width} × ${layout.multiParagraph.height}, " +
            "line=${layout.getLineLeft(0)}..${layout.getLineRight(0)}, overflow=${layout.hasVisualOverflow}"
        assertEquals(bounds, 1, layout.lineCount)
        assertFalse(bounds, layout.hasVisualOverflow)
        val button = compose.onNodeWithContentDescription(activity.getString(R.string.onboarding_read_privacy))
        button.assertIsDisplayed()
        val visible = button.fetchSemanticsNode().boundsInRoot
        val measured = button.getUnclippedBoundsInRoot()
        val height = with(button.fetchSemanticsNode().layoutInfo.density) { measured.height.toPx() }
        assertEquals("Partially hidden call to action", height, visible.height, 1f)
        assertTrue("Offscreen call to action", measured.bottom <= compose.onRoot().getUnclippedBoundsInRoot().bottom)
        button.performScrollTo().assertIsDisplayed().performClick()
        compose.waitForIdle()
        snapshot("policy-$name")
        val title = compose.onNodeWithText(activity.getString(R.string.privacy_policy)).assertIsDisplayed()
        assertTrue("Reading column is too wide", title.getUnclippedBoundsInRoot().width <= 660.dp)
        compose.onNodeWithText(activity.getString(R.string.i_agree)).performScrollTo().assertIsDisplayed()
    }

    private fun snapshot(name: String) {
        val folder = System.getenv("LIBREPODS_SCREENSHOT_DIR") ?: return
        val bitmap = compose.onRoot().captureToImage().asAndroidBitmap()
        try {
            val file = File(folder, "$name-sdk${Build.VERSION.SDK_INT}.png")
            file.parentFile?.mkdirs()
            file.outputStream().use { check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) }
        } finally {
            bitmap.recycle()
        }
    }
}
