package me.kavishdevar.librepods.presentation.components.primitives

import android.app.Application
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Icon
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertHeightIsEqualTo
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertWidthIsEqualTo
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.click
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import me.kavishdevar.librepods.R
import me.kavishdevar.librepods.data.app.AccessibilitySettings
import me.kavishdevar.librepods.data.app.Design
import me.kavishdevar.librepods.data.app.DesignSystem
import me.kavishdevar.librepods.presentation.ComposeScreenTest
import me.kavishdevar.librepods.presentation.assertReadableText
import me.kavishdevar.librepods.presentation.design.LibrePodsTheme
import me.kavishdevar.librepods.presentation.icons.LocalIcons
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [33, 37], qualifiers = "w790dp-h520dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ToolbarUiTest : ComposeScreenTest() {
    private var title by mutableStateOf("Neuigkeiten")
    private var direction by mutableStateOf(LayoutDirection.Ltr)
    private var width by mutableStateOf(320)
    private var back by mutableStateOf(true)
    private var action by mutableStateOf(true)
    private var enabled by mutableStateOf(true)
    private var presses = 0

    private fun show(system: DesignSystem, scale: Float = 2f) {
        render(system, scale) {
            CompositionLocalProvider(LocalLayoutDirection provides direction) {
                Box(Modifier.width(width.dp).fillMaxHeight()) {
                    StyledScaffold(
                        title = title, navigateBack = if (back) ({ presses++ }) else null,
                        actionButtons = if (!action) emptyList() else listOf({ haze ->
                            StyledIconButton(onClick = { presses++ }, enabled = enabled, hazeInput = haze) {
                                Icon(LocalIcons.current.Play, "Play")
                            }
                        })
                    ) { _, _ -> }
                }
            }
        }
    }

    private fun icon(label: String) = compose.onNodeWithContentDescription(label)
    private fun assertSpace(): TextLayoutResult {
        val heading = compose.onNodeWithText(title).assertIsDisplayed()
        val bounds = heading.fetchSemanticsNode().boundsInRoot
        val layouts = mutableListOf<TextLayoutResult>()
        heading.performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
        assertEquals(1, layouts.single().lineCount)
        assertTrue(bounds.width > 1 && layouts.single().getLineBottom(0) <= bounds.height + 1f)
        fun separate(label: String, start: Boolean) {
            val button = icon(label).assertIsDisplayed().fetchSemanticsNode().boundsInRoot
            val atLeft = start == (direction == LayoutDirection.Ltr)
            assertTrue("Title $bounds overlaps $label $button",
                if (atLeft) bounds.left >= button.right else bounds.right <= button.left)
        }
        if (back) separate(host.get().getString(R.string.back), true)
        if (action) separate("Play", false)
        return layouts.single()
    }

    @Test fun localizedTitlesFitAtLargeTypeInMaterial() = checkLocalizedTitles(DesignSystem.Material)

    @Test fun localizedTitlesFitAtLargeTypeInApple() = checkLocalizedTitles(DesignSystem.Apple)

    private fun checkLocalizedTitles(system: DesignSystem) {
        show(system)
        val clipped = mutableListOf<String>()
        for (dir in LayoutDirection.entries) {
            for (size in listOf(300, 320, 360, 560)) {
                for (label in listOf("Діагностика", "Diagnóstico", "Neuigkeiten", "诊断", "Chẩn đoán")) {
                    compose.runOnIdle {
                        direction = dir
                        width = size
                        title = label
                        back = size != 300
                    }
                    val layout = assertSpace()
                    if (layout.isLineEllipsized(0) || layout.getLineEnd(0) != label.length) {
                        clipped.add("$dir $label at ${size}dp in ${layout.size.width}px (${layout.layoutInput.style.fontSize})")
                    }
                }
            }
        }
        assertTrue(clipped.joinToString(), clipped.isEmpty())
    }

    @Test fun appleTitleLeavesRoomForActionButtonsAtEachEdge() {
        show(DesignSystem.Apple)
        for (dir in LayoutDirection.entries) {
            for (size in listOf(320, 360, 560, 760)) {
                for ((leading, trailing) in listOf(true to true, true to false, false to true, false to false)) {
                    compose.runOnIdle {
                        direction = dir
                        width = size
                        back = leading
                        action = trailing
                        title = if (trailing && leading) "Extremely long headphone name · 123456789012345" else "Neuigkeiten"
                    }
                    assertSpace()
                }
            }
        }
    }

    @Test fun appleToolbarIconsStaySharpAtLargeType() = verifyAppleIcons(2f)

    @Test fun glassControlsKeepTheForegroundSharpAtNormalType() = verifyAppleIcons(1f)

    private fun verifyAppleIcons(scale: Float) {
        show(DesignSystem.Apple, scale)
        for (label in listOf(host.get().getString(R.string.back), "Play")) {
            compose.onNodeWithContentDescription(label, useUnmergedTree = true).assertReadableText(label)
        }
    }

    @Test fun appleIconButtonHasAnIndependentTouchTargetAtLargeType() {
        show(DesignSystem.Apple)
        icon("Play").assertHeightIsEqualTo(48.dp).assertWidthIsEqualTo(48.dp)
        compose.runOnIdle { enabled = false }
        icon("Play").assertIsNotEnabled()
        compose.runOnIdle { enabled = true }
        icon("Play").performClick()
        assertEquals(1, presses)
    }

    @Test fun disabledAndCancelledActionsAreSilentAndATapTicksOnlyOnce() {
        val feedback = mutableListOf<HapticFeedbackType>()
        val recorder = object : HapticFeedback {
            override fun performHapticFeedback(hapticFeedbackType: HapticFeedbackType) {
                feedback.add(hapticFeedbackType)
            }
        }
        enabled = false
        render(DesignSystem.Apple) {
            CompositionLocalProvider(LocalHapticFeedback provides recorder) {
                StyledIconButton(onClick = { presses++ }, enabled = enabled) {
                    Icon(LocalIcons.current.Play, "Play")
                }
            }
        }
        icon("Play").assertIsNotEnabled().performTouchInput { click() }
        compose.runOnIdle { enabled = true }
        icon("Play").performTouchInput { down(center); cancel() }
        compose.runOnIdle {
            assertTrue(feedback.isEmpty())
            assertEquals(0, presses)
        }
        icon("Play").performTouchInput { click() }
        compose.runOnIdle {
            assertEquals(listOf(HapticFeedbackType.ContextClick), feedback)
            assertEquals(1, presses)
        }
    }

    @Test fun materialTitleAlsoKeepsControlsClear() {
        show(DesignSystem.Material)
        assertSpace()
        compose.runOnIdle { direction = LayoutDirection.Rtl }
        assertSpace()
    }

    @Test fun appleReducedTransparencyKeepsScrollingContentBehindTheTitle() =
        verifyOpaqueToolbar(DesignSystem.Apple)

    @Test fun materialReducedTransparencyOverridesBlurPreference() =
        verifyOpaqueToolbar(DesignSystem.Material)

    @Test fun largeAppleHeadingsCannotMixWithScrollingLabels() =
        verifyOpaqueToolbar(DesignSystem.Apple, fontScale = 1.8f, reduceTransparency = false)

    @Test fun largeMaterialHeadingsCannotMixWithScrollingLabels() =
        verifyOpaqueToolbar(DesignSystem.Material, fontScale = 2f, reduceTransparency = false)

    private fun verifyOpaqueToolbar(
        system: DesignSystem, fontScale: Float = 1f, reduceTransparency: Boolean = true
    ) {
        var underneath by mutableStateOf(Color.Red)
        renderRaw(fontScale) {
            LibrePodsTheme(
                design = Design(system = system, blurTopBarInMaterial = true),
                accessibilitySettings = AccessibilitySettings(reduceTransparency = reduceTransparency)
            ) {
                StyledScaffold(title = title, navigateBack = {}) { _, _ ->
                    Box(Modifier.fillMaxSize().background(underneath))
                }
            }
        }
        fun image() = compose.onNodeWithText(title).captureToImage().asAndroidBitmap()
        val before = image()
        compose.runOnIdle { underneath = Color.Blue }
        val after = image()
        assertTrue("Page color leaked into opaque title", before.sameAs(after))
        before.recycle()
        after.recycle()
    }
}
