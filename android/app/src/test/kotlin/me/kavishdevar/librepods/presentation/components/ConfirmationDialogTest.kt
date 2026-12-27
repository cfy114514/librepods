package me.kavishdevar.librepods.presentation.components

import android.app.Application
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.*
import androidx.compose.ui.unit.dp
import me.kavishdevar.librepods.R
import me.kavishdevar.librepods.data.app.DesignSystem
import me.kavishdevar.librepods.presentation.ComposeScreenTest
import me.kavishdevar.librepods.presentation.assertReadableText
import me.kavishdevar.librepods.presentation.components.primitives.StyledConfirmationDialog
import me.kavishdevar.librepods.presentation.saveSnapshot
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowDialog

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [33, 37], qualifiers = "w370dp-h750dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ConfirmationDialogTest : ComposeScreenTest() {
    private val visible = mutableStateOf(true)
    private var confirmed = 0
    private var dismissed = 0

    private fun show(design: DesignSystem) {
        render(design) {
            StyledConfirmationDialog(
                visible = visible.value,
                title = host.get().getString(R.string.hrm_history_clear),
                message = host.get().getString(R.string.hrm_history_clear_hint),
                confirmText = host.get().getString(R.string.hrm_history_clear_action),
                dismissText = host.get().getString(R.string.cancel),
                onConfirm = { confirmed++; visible.value = false },
                onDismiss = { dismissed++; visible.value = false }
            )
        }
    }

    private fun action(id: Int): SemanticsNodeInteraction {
        val link = row(id)
        if (hasAnyAncestor(hasScrollAction()).matches(link.fetchSemanticsNode())) link.performScrollTo()
        return link.assertIsDisplayed().assertHasClickAction().assertHeightIsAtLeast(48.dp)
    }

    private fun large(design: DesignSystem) {
        show(design)
        row(R.string.hrm_history_clear).assertIsDisplayed()
        action(R.string.cancel).performClick()
        assertFalse(visible.value)
        assertEquals(0, confirmed)
        assertEquals(1, dismissed)
        compose.runOnIdle { visible.value = true }
        val button = action(R.string.hrm_history_clear_action)
        compose.onNode(isDialog()).saveSnapshot("confirm-large-$design")
        compose.onNodeWithText(host.get().getString(R.string.hrm_history_clear_action), useUnmergedTree = true)
            .assertReadableText("$design confirm label")
        button.performClick()
        assertFalse(visible.value)
        assertEquals(1, confirmed)
        assertEquals(1, dismissed)
    }

    @Test @Config(qualifiers = "de-w560dp-h300dp-land-xhdpi", fontScale = 2f)
    fun materialActionsStillFitShortLandscape() = large(DesignSystem.Material)

    @Test @Config(qualifiers = "de-w320dp-h500dp-night-xhdpi", fontScale = 2f)
    fun appleActionsStillFitNarrowPortrait() = large(DesignSystem.Apple)

    @Test fun appleBackDismissesWithoutConfirmingOrLeavingThePage() {
        show(DesignSystem.Apple)
        compose.onNode(isDialog()).assertExists().saveSnapshot("confirm-apple")
        val window = checkNotNull(ShadowDialog.getLatestDialog())
        @Suppress("DEPRECATION")
        compose.runOnIdle { window.onBackPressed() }
        compose.onNode(isDialog()).assertDoesNotExist()
        assertEquals(0, confirmed)
        assertEquals(1, dismissed)
        assertFalse(host.get().isFinishing)
    }

    @Test @Config(qualifiers = "zh-rCN-w360dp-h660dp-night-xhdpi")
    fun materialNightMakesTheConfirmLabelReadable() {
        show(DesignSystem.Material)
        compose.onNode(isDialog()).saveSnapshot("confirm-night")
        compose.onNodeWithText(host.get().getString(R.string.hrm_history_clear_action), useUnmergedTree = true)
            .assertReadableText("Material night confirm label")
    }
}
