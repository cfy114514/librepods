package me.kavishdevar.librepods.presentation.screens.apple

import android.app.Application
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Surface
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import androidx.compose.ui.unit.dp
import me.kavishdevar.librepods.R
import me.kavishdevar.librepods.data.HearingChannel
import me.kavishdevar.librepods.data.HearingSettings
import me.kavishdevar.librepods.data.app.DesignSystem
import me.kavishdevar.librepods.presentation.ComposeScreenTest
import me.kavishdevar.librepods.presentation.saveSnapshot
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [33, 37], qualifiers = "w360dp-h760dp-hdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class HearingEditorTest : ComposeScreenTest() {
    private val profile = HearingSettings(
        HearingChannel(FloatArray(8) { 17.5f }, -0.5f, 0.125f, false, 0.75f),
        HearingChannel(FloatArray(8) { 23f }, 0.8f, -0.3f, true, 0.25f),
        ownVoiceAmplification = 0.1234f
    )
    private val generation = mutableStateOf(0)
    private val writes = mutableListOf<HearingSettings>()

    private fun show(
        design: DesignSystem, test: Boolean = false, custom: Boolean = false, scale: Float = 1f,
        verified: Boolean = false
    ) = render(design, scale) {
        Surface {
            Column(
                Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                key(generation.value) {
                    HearingProfileEditor(profile, custom, test, verified) { writes += it }
                }
            }
        }
    }

    private fun action(id: Int) = compose.onNode(hasClickAction() and hasText(host.get().getString(id)))

    private fun tap(id: Int) {
        val node = action(id)
        if (hasAnyAncestor(hasScrollAction()).matches(node.fetchSemanticsNode())) node.performScrollTo()
        node.assertIsDisplayed().performClick()
        compose.waitForIdle()
    }

    private fun option(id: Int) = compose.onNode(
        hasText(host.get().getString(id)) and SemanticsMatcher.keyIsDefined(SemanticsProperties.Selected)
    )

    private fun adjust(name: String, value: Float) {
        compose.onNodeWithContentDescription(name).performScrollTo()
            .performSemanticsAction(SemanticsActions.SetProgress) { assertTrue(it(value)) }
        compose.waitForIdle()
    }

    private fun field(side: Int, frequency: Int) = compose.onNodeWithContentDescription(
        host.get().getString(R.string.att_eq_side, host.get().getString(side), frequency)
    )

    @Test fun changingTheRightEarRequiresReviewAndNeverCopiesTheOtherChannel() {
        show(DesignSystem.Material)
        option(R.string.left).assertIsSelected()
        option(R.string.right).performClick()
        action(R.string.att_review).assertIsNotEnabled()
        snapshot("hearing-ear-choice")
        adjust(host.get().getString(R.string.tone), 0.5f)
        tap(R.string.att_review)
        compose.onNode(isDialog()).assertIsDisplayed().saveSnapshot("hearing-review")
        compose.onNodeWithText("Right · Tone\n-30% → 50%", substring = true).assertExists()
        tap(R.string.cancel)
        assertTrue(writes.isEmpty())
        tap(R.string.att_review)
        tap(R.string.att_apply)
        assertEquals(profile.copy(right = profile.right.copy(tone = 0.5f)), writes.single())
    }

    @Test fun bothEarsCanChangeOneValueWithoutChangingBalanceOrOtherBands() {
        show(DesignSystem.Apple)
        option(R.string.att_both_ears).performClick()
        action(R.string.att_review).assertIsNotEnabled()
        adjust(host.get().getString(R.string.ambient_noise_reduction), 0.6f)
        tap(R.string.att_review)
        compose.onNodeWithText("75% → 60%", substring = true).assertExists()
        compose.onNodeWithText("25% → 60%", substring = true).assertExists()
        tap(R.string.att_apply)
        assertEquals(profile.copy(
            left = profile.left.copy(noiseReduction = 0.6f),
            right = profile.right.copy(noiseReduction = 0.6f)
        ), writes.single())
    }

    @Test fun sharedGainReportsItsActualLimitsAndPreservesBalanceAtTheCeiling() {
        show(DesignSystem.Material)
        option(R.string.att_both_ears).performClick()
        val gain = host.get().getString(R.string.amplification)
        val limit = compose.onNodeWithContentDescription(gain)
            .fetchSemanticsNode().config[SemanticsProperties.ProgressBarRangeInfo].range
        assertEquals(-0.35f, limit.start, 1e-6f)
        assertEquals(0.35f, limit.endInclusive, 1e-6f)
        adjust(gain, 1f)
        tap(R.string.att_review)
        compose.onNodeWithText("-50% → -30%", substring = true).assertExists()
        compose.onNodeWithText("80% → 100%", substring = true).assertExists()
        tap(R.string.att_apply)
        val result = writes.single()
        assertEquals(profile.balance, result.balance, 1e-6f)
        assertEquals(-0.3f, result.left.amplification, 1e-6f)
        assertEquals(1f, result.right.amplification, 1e-6f)
    }

    @Test fun oppositeExtremesRequireAnExplicitBalanceChangeBeforeSharedGainCanMove() {
        show(DesignSystem.Apple)
        option(R.string.att_both_ears).performClick()
        val gain = compose.onNodeWithContentDescription(host.get().getString(R.string.amplification))
        val balance = host.get().getString(R.string.balance)
        adjust(balance, 2f)
        gain.assertIsNotEnabled()
        adjust(balance, 0f)
        gain.assertIsEnabled()
        tap(R.string.att_undo)
        action(R.string.att_review).assertIsNotEnabled()
        assertTrue(writes.isEmpty())
    }

    @Test fun transparencyBandEditsStayWithTheSelectedEarAndCanBeDiscarded() {
        show(DesignSystem.Material, custom = true)
        option(R.string.right).performClick()
        adjust(host.get().getString(R.string.att_band, 8, 23f), 32f)
        tap(R.string.att_undo)
        action(R.string.att_review).assertIsNotEnabled()
        adjust(host.get().getString(R.string.att_band, 1, 23f), 7f)
        tap(R.string.att_review)
        compose.onNodeWithText("Right · Band 1\n23 → 7", substring = true).assertExists()
        tap(R.string.att_apply)
        val copy = profile.right.eq.copyOf().apply { set(0, 7f) }
        assertEquals(profile.copy(right = profile.right.copy(eq = copy)), writes.single())
    }

    @Test @Config(qualifiers = "zh-rCN-w320dp-h610dp-hdpi")
    fun largeFieldsStackAndInvalidEditsCannotSaveThePreviousValidDraft() {
        show(DesignSystem.Apple, test = true, scale = 2f)
        val left = field(R.string.left, 250).assertIsDisplayed()
        val right = field(R.string.right, 250).assertIsDisplayed()
        assertTrue(left.fetchSemanticsNode().boundsInRoot.bottom <= right.fetchSemanticsNode().boundsInRoot.top)
        snapshot("hearing-large")
        left.performTextReplacement("23,5")
        action(R.string.att_review).assertIsEnabled()
        right.performTextReplacement("1.")
        action(R.string.att_review).assertIsNotEnabled()
        tap(R.string.att_undo)
        action(R.string.att_review).assertIsNotEnabled()
        field(R.string.right, 8000).performScrollTo().performTextReplacement("100")
        tap(R.string.att_review)
        compose.onNodeWithText("23 → 100", substring = true).assertExists()
        compose.onNode(isDialog()).saveSnapshot("hearing-test-review")
        tap(R.string.att_apply)
        val expected = profile.right.eq.copyOf().apply { set(7, 100f) }
        assertEquals(profile.copy(right = profile.right.copy(eq = expected)), writes.single())
    }

    @Test fun reconnectDuringReviewDropsThePendingChangeEvenIfValuesMatch() {
        show(DesignSystem.Material, test = true)
        field(R.string.left, 500).performTextReplacement("33")
        tap(R.string.att_review)
        compose.onNode(isDialog()).assertIsDisplayed()
        compose.runOnIdle { generation.value++ }
        compose.onNode(isDialog()).assertDoesNotExist()
        action(R.string.att_review).assertIsNotEnabled()
        assertTrue(writes.isEmpty())
    }

    @Test fun verifiedStatusOnlyDescribesTheActualSavedValues() {
        show(DesignSystem.Apple, test = true, verified = true)
        val confirmation = compose.onNodeWithText(host.get().getString(R.string.att_verified))
        confirmation.assertIsDisplayed()
        field(R.string.left, 250).performTextReplacement("41")
        confirmation.assertDoesNotExist()
        tap(R.string.att_undo)
        confirmation.assertExists()
        assertTrue(writes.isEmpty())
    }

    @Test fun enablingRequiresFreshConsentAfterReconnectOrAccessChanges() {
        val session = mutableStateOf<Long?>(1L)
        val access = mutableStateOf(true)
        val enabled = mutableStateOf(false)
        val changes = mutableListOf<Pair<Boolean, Long>>()
        render(DesignSystem.Material) {
            HearingAidControls(session.value, access.value, enabled.value, null, {}, {}) { on, owner ->
                changes.add(on to owner)
                true
            }
        }
        val toggle = compose.onNode(isToggleable())
        val dialog = compose.onNode(isDialog())

        toggle.assertIsOff().performClick()
        dialog.assertIsDisplayed()
        compose.runOnIdle { session.value = 2 }
        dialog.assertDoesNotExist()
        toggle.performClick()
        dialog.assertIsDisplayed()
        compose.runOnIdle { access.value = false }
        dialog.assertDoesNotExist()
        toggle.assertIsNotEnabled()
        compose.runOnIdle { access.value = true }
        dialog.assertDoesNotExist()
        toggle.performClick()
        dialog.assertIsDisplayed()
        compose.runOnIdle { enabled.value = true }
        dialog.assertDoesNotExist()
        compose.runOnIdle { enabled.value = false }
        dialog.assertDoesNotExist()
        toggle.performClick()
        compose.runOnIdle { session.value = null }
        dialog.assertDoesNotExist()
        toggle.assertIsNotEnabled()
        compose.runOnIdle { session.value = 3 }
        dialog.assertDoesNotExist()
        assertTrue(changes.isEmpty())
        toggle.performClick()
        tap(R.string.att_enable)
        assertEquals(listOf(true to 3L), changes)
    }
}
