package me.kavishdevar.librepods.presentation.screens.settings

import android.app.Application
import android.content.Intent
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import me.kavishdevar.librepods.R
import me.kavishdevar.librepods.data.app.DesignSystem
import me.kavishdevar.librepods.presentation.ComposeScreenTest
import me.kavishdevar.librepods.presentation.assertReadableText
import me.kavishdevar.librepods.presentation.saveSnapshot
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [33, 37], qualifiers = "w390dp-h800dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ContactDraftTest : ComposeScreenTest() {
    private var visible by mutableStateOf(true)
    private var accept = false
    private val opened = mutableListOf<Intent>()
    private val open get() = compose.onNodeWithContentDescription(host.get().getString(R.string.contact_open_draft))
    private val options get() = row(R.string.contact_include_details)
    private val fields get() = compose.onAllNodes(hasSetTextAction())

    private fun show(design: DesignSystem = DesignSystem.Material, fontScale: Float = 1f) {
        render(design, fontScale) {
            ContactDraftSheet(visible, rememberLayerBackdrop(), { visible = false }) {
                opened.add(it)
                accept
            }
        }
    }

    private fun fill() {
        open.assertIsNotEnabled()
        fields[0].performTextInput("Studio")
        open.assertIsNotEnabled()
        fields[1].performTextInput("Left bud\nRight bud")
        open.assertIsEnabled()
    }

    @Test fun theMailClientGetsOnlyTheMessageUnlessTheDisplayedDetailsAreSelected() {
        show()
        fill()
        compose.onNodeWithText("contact@kavish.xyz").assertIsDisplayed()
        options.assertIsOff()
        open.performScrollTo().assertIsDisplayed()
        open.assertReadableText("Enabled email action")
        open.performClick()
        val request = opened.single()
        assertEquals(Intent.ACTION_SENDTO, request.action)
        assertEquals("mailto:", request.dataString)
        assertArrayEquals(arrayOf("contact@kavish.xyz"), request.getStringArrayExtra(Intent.EXTRA_EMAIL))
        assertEquals("LibrePods: Studio", request.getStringExtra(Intent.EXTRA_SUBJECT))
        assertEquals("Left bud\nRight bud", request.getStringExtra(Intent.EXTRA_TEXT))
        assertTrue(visible)
        compose.onNodeWithText("Studio").assertIsDisplayed()
        options.performScrollTo().performClick().assertIsOn()
        val details = IssueDetails().emailPreview()
        compose.onNodeWithText(details).assertIsDisplayed()
        accept = true
        open.performScrollTo().performClick()
        assertEquals("Left bud\nRight bud\n\n----------\n$details", opened.last().getStringExtra(Intent.EXTRA_TEXT))
        compose.waitForIdle()
        assertFalse(visible)
        compose.runOnIdle { visible = true }
        options.assertIsOff()
        open.assertIsNotEnabled()
        compose.onNodeWithText("Studio").assertDoesNotExist()
    }

    @Test @Config(qualifiers = "de-w320dp-h500dp-xhdpi", fontScale = 2f)
    fun largeTypeCanScrollFromBothFieldsToThePrivacyChoiceAndBackToTheDraftAction() {
        show(fontScale = 2f)
        fill()
        options.performScrollTo().assertIsDisplayed().performClick()
        compose.onAllNodes(isRoot())[1].saveSnapshot("feedback-details-large")
        open.performScrollTo().assertIsDisplayed().assertIsEnabled()
        compose.onAllNodes(isRoot())[1].saveSnapshot("feedback-header-large")
        open.performClick()
        assertEquals(1, opened.size)
        assertTrue(visible)
    }

    @Test @Config(qualifiers = "zh-rCN-w360dp-h650dp-xhdpi", fontScale = 1.4f)
    fun closingAndReopeningTheAppleSheetDoesNotSendOrLoseDraftText() {
        show(DesignSystem.Apple, 1.4f)
        fill()
        compose.onNodeWithContentDescription(host.get().getString(R.string.contact_close))
            .performScrollTo().assertIsDisplayed().performClick()
        compose.waitForIdle()
        assertFalse(visible)
        compose.runOnIdle { visible = true }
        compose.onNodeWithText("Studio").assertIsDisplayed()
        open.assertIsEnabled().assertIsDisplayed()
        compose.onAllNodes(isRoot())[1].saveSnapshot("feedback-apple-zh")
        assertTrue(opened.isEmpty())
    }
}
