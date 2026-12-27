package me.kavishdevar.librepods.presentation.screens.onboarding

import android.app.Application
import android.content.ComponentName
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.SemanticsNodeInteractionsProvider
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.unit.dp
import me.kavishdevar.librepods.BuildConfig
import me.kavishdevar.librepods.R
import me.kavishdevar.librepods.data.app.DesignSystem
import me.kavishdevar.librepods.presentation.ComposeScreenTest
import me.kavishdevar.librepods.presentation.activities.PrivacyPolicyActivity
import me.kavishdevar.librepods.presentation.activities.PrivacyPolicyScreen
import me.kavishdevar.librepods.presentation.screens.settings.PolicyAndLicenses
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

internal fun SemanticsNodeInteractionsProvider.scrollPolicyTo(text: String): SemanticsNodeInteraction {
    onNode(hasScrollToIndexAction()).performScrollToNode(hasText(text))
    return onNodeWithText(text).performScrollTo()
}

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [Config.OLDEST_SDK, 37])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PrivacyPolicyTest : ComposeScreenTest() {
    @Test @Config(qualifiers = "zh-rCN-w360dp-h690dp-hdpi")
    fun settingsOpensTheLocalPolicyAndKeepsLicensesSeparate() {
        var licenses = 0
        render { PolicyAndLicenses { licenses++ } }
        val activity = host.get()
        row(R.string.privacy_policy).assertIsDisplayed().performClick()
        val intent = shadowOf(activity).nextStartedActivity
        assertEquals(ComponentName(activity, PrivacyPolicyActivity::class.java), intent.component)
        assertNull(intent.data)
        assertNull(intent.extras)
        assertEquals(0, licenses)
        row(R.string.open_source_licenses).performClick()
        assertEquals(1, licenses)
        assertNull(shadowOf(activity).nextStartedActivity)
    }

    @Test @Config(qualifiers = "fr-w680dp-h340dp-land-night-hdpi")
    fun healthAndSettingsReadersCanReachTheEndAndLeaveWithoutConsent() {
        var back = 0
        render(DesignSystem.Apple, fontScale = 2f) { PrivacyPolicyScreen { back++ } }
        val activity = host.get()
        row(R.string.privacy_updated).assertIsDisplayed()
        row(R.string.privacy_contact_details).assertDoesNotExist()
        compose.scrollPolicyTo(activity.getString(R.string.privacy_contact_details)).assertIsDisplayed()
        row(R.string.i_agree).assertDoesNotExist()
        snapshot("policy-readonly-large")
        compose.onNodeWithContentDescription(activity.getString(R.string.back)).assertIsDisplayed().performClick()
        assertEquals(1, back)
    }

    @Test @Config(qualifiers = "zh-rCN-w395dp-h780dp-hdpi")
    fun setupProvidesNavigableHeadingsAndAnExplicitFinalAction() {
        var accepted = 0
        render { PrivacyPolicyPage { accepted++ } }
        val activity = host.get()
        val heading = SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading)
        row(R.string.privacy_overview).assert(heading)
        row(R.string.i_agree).assertDoesNotExist()
        snapshot("policy-setup")
        compose.scrollPolicyTo(activity.getString(R.string.privacy_recording_copy)).assertIsDisplayed()
        compose.scrollPolicyTo(activity.getString(R.string.media_eq_privacy)).assertIsDisplayed()
        val payment = if (BuildConfig.PLAY_BUILD) R.string.privacy_play else R.string.privacy_sponsors
        for (id in listOf(R.string.privacy_audio_title, R.string.privacy_local_title,
            R.string.privacy_third_party, R.string.privacy_payments, payment, R.string.contact)) {
            compose.scrollPolicyTo(activity.getString(id)).assertIsDisplayed().assert(heading)
        }
        val consent = compose.scrollPolicyTo(activity.getString(R.string.i_agree))
        consent.assertIsDisplayed().assertHeightIsAtLeast(48.dp)
        assertEquals(0, accepted)
        consent.performClick()
        assertEquals(1, accepted)
    }
}
