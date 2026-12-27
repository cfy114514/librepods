package me.kavishdevar.librepods.presentation.navigation

import android.app.Application
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import me.kavishdevar.librepods.R
import me.kavishdevar.librepods.core.bluetooth.MacAddress
import me.kavishdevar.librepods.core.devices.Device
import me.kavishdevar.librepods.presentation.ComposeScreenTest
import me.kavishdevar.librepods.presentation.screens.onboarding.OnboardingScreen
import me.kavishdevar.librepods.presentation.screens.onboarding.scrollPolicyTo
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [33, 37])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class OnboardingEntryTest : ComposeScreenTest() {
    @Test @Config(qualifiers = "w1160dp-h820dp-land-mdpi")
    fun setupMovesOffTheHingeWithoutLosingTheOpenPolicy() {
        val gap = mutableStateOf<FoldGap?>(FoldGap(true, 470.dp, 515.dp))
        render {
            SinglePaneWindow(gap.value) { OnboardingScreen { fail("Setup finished without confirmation") } }
        }
        val read = compose.onNodeWithContentDescription(host.get().getString(R.string.onboarding_read_privacy))
        assertTrue(read.assertIsDisplayed().fetchSemanticsNode().boundsInRoot.left >= 515f)
        snapshot("setup-hinge")
        read.performClick()
        row(R.string.privacy_policy).assertIsDisplayed()
        compose.runOnIdle { gap.value = FoldGap(false, 300.dp, 340.dp) }
        val title = row(R.string.privacy_policy).assertIsDisplayed()
        assertTrue(title.fetchSemanticsNode().boundsInRoot.top >= 340f)
        snapshot("policy-tabletop")
        compose.runOnIdle { gap.value = null }
        row(R.string.privacy_policy).assertIsDisplayed()
        compose.scrollPolicyTo(host.get().getString(R.string.i_agree)).assertIsDisplayed()
    }

    @Test @Config(qualifiers = "fr-w360dp-h661dp-hdpi")
    fun setupCanShowAndRestoreThePolicyBeforeDeviceDataIsAvailable() {
        val visible = mutableStateOf(true)
        val unavailable = object : State<Map<MacAddress, Device<*, *, *>>> {
            override val value: Map<MacAddress, Device<*, *, *>>
                get() = error("Setup must not read the paired device list")
        }

        render(fontScale = 2f) {
            val holder = rememberSaveableStateHolder()
            if (visible.value) holder.SaveableStateProvider("activity") {
                NavigationRoot(
                    showOnboarding = true,
                    showReleaseNotes = true,
                    updatesShown = { fail("Setup consumed the release notes") },
                    onboardingComplete = { fail("Setup finished without confirmation") },
                    devicesReady = false,
                    devicesState = unavailable
                )
            }
        }
        val readPolicy = host.get().getString(R.string.onboarding_read_privacy)
        compose.onNodeWithContentDescription(readPolicy).assertIsDisplayed().performClick()
        row(R.string.privacy_policy).assertIsDisplayed()
        compose.runOnIdle { visible.value = false }
        compose.waitForIdle()
        compose.runOnIdle { visible.value = true }
        row(R.string.privacy_policy).assertIsDisplayed()
        compose.scrollPolicyTo(host.get().getString(R.string.i_agree)).assertIsDisplayed()
        compose.runOnIdle { host.get().onBackPressedDispatcher.onBackPressed() }
        compose.onNodeWithContentDescription(readPolicy).assertIsDisplayed()
    }
}
