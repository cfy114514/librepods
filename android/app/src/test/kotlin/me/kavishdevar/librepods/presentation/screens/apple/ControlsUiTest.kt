package me.kavishdevar.librepods.presentation.screens.apple

import android.app.Application
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.height
import androidx.compose.ui.unit.dp
import androidx.compose.ui.test.onNodeWithContentDescription
import me.kavishdevar.librepods.presentation.components.apple.NoiseControlSettings
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import me.kavishdevar.librepods.R
import me.kavishdevar.librepods.core.bluetooth.aacp.types.CustomEq
import me.kavishdevar.librepods.core.devices.AppleSettings
import me.kavishdevar.librepods.core.devices.AppleState
import me.kavishdevar.librepods.data.app.Design
import me.kavishdevar.librepods.data.app.DesignSystem
import me.kavishdevar.librepods.presentation.components.apple.ConversationControls
import me.kavishdevar.librepods.presentation.design.LibrePodsTheme
import me.kavishdevar.librepods.presentation.screens.DeviceListGuide
import me.kavishdevar.librepods.presentation.screens.DeviceListPrompt
import me.kavishdevar.librepods.presentation.viewmodel.AppleUiState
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
@Config(sdk = [33, 37], application = Application::class, qualifiers = "w390dp-h840dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ControlsUiTest {
    @get:Rule val compose = createEmptyComposeRule()
    private lateinit var controller: ActivityController<ComponentActivity>

    private fun render(system: DesignSystem = DesignSystem.Material, content: @Composable () -> Unit) {
        controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        controller.get().setContent {
            LibrePodsTheme(design = Design(system = system), content = content)
        }
        compose.waitForIdle()
    }

    @After fun cleanup() {
        if (::controller.isInitialized) controller.pause().stop().destroy()
    }

    @Test fun pairingGuideShowsTheRightRecoveryActionForEachState() {
        val prompt = mutableStateOf(DeviceListPrompt.LOADING)
        val actions = mutableListOf<DeviceListPrompt>()
        render { DeviceListGuide(prompt.value) { actions += prompt.value } }
        val activity = controller.get()
        compose.onNodeWithText(activity.getString(R.string.devices_loading)).assertIsDisplayed()
        compose.onNodeWithText(activity.getString(R.string.devices_settings)).assertDoesNotExist()
        for (case in DeviceListPrompt.entries.filter { it.button != null }) {
            compose.runOnIdle { prompt.value = case }
            compose.onNodeWithText(activity.getString(case.title)).assertIsDisplayed()
            compose.onNodeWithText(activity.getString(checkNotNull(case.button))).assertIsDisplayed().performClick()
            compose.runOnIdle { assertEquals(case, actions.last()) }
        }
    }

    @Test fun openingEqualizerDoesNotWriteAndResetSendsOneChange() {
        val writes = mutableListOf<Triple<Int, Int, Int>>()
        val state = AppleUiState(state = AppleState(customEq = CustomEq(2, 10, 67, 90)))
        render {
            EqualizerScreen(state, null, {}, { low, mid, high -> writes += Triple(low, mid, high) })
        }
        compose.mainClock.advanceTimeBy(500)
        compose.runOnIdle { assertTrue("Opening the equalizer wrote $writes", writes.isEmpty()) }
        compose.onNodeWithText(controller.get().getString(R.string.reset)).performScrollTo().performClick()
        compose.mainClock.advanceTimeBy(500)
        compose.runOnIdle { assertEquals(listOf(Triple(50, 50, 50)), writes) }
    }

    @Test fun materialModeOptionsRespectModelCapabilities() = checkModes(DesignSystem.Material)

    @Test fun appleModeOptionsRespectModelCapabilities() = checkModes(DesignSystem.Apple)

    private fun checkModes(system: DesignSystem) {
        val actions = mutableListOf<Int>()
        render(system) {
            NoiseControlSettings(
                modifier = Modifier.height(100.dp),
                showOffListeningMode = false,
                noiseControlModeValue = 3,
                onNoiseControlModeChanged = { actions += it },
                onAdaptiveStrengthChanged = { fail("Unexpected strength change") },
                supportsAdaptive = false
            )
        }
        fun button(id: Int) = compose.onNodeWithContentDescription(controller.get().getString(id))
        button(R.string.adaptive).assertDoesNotExist()
        button(R.string.off).assertDoesNotExist()
        button(R.string.transparency).assertIsDisplayed()
        button(R.string.noise_cancellation).assertIsDisplayed().performClick()
        compose.runOnIdle { assertEquals(listOf(2), actions) }
    }

    @Test
    @Config(qualifiers = "zh-rCN-w390dp-h840dp-xxhdpi")
    fun historyDialogKeepsTheChosenWindowWhenTemporarilyHidden() {
        val preferences = mutableStateOf(AppleSettings())
        render {
            BatteryHistorySettings(preferences.value) { edit -> preferences.value = edit(preferences.value) }
        }
        val activity = controller.get()
        compose.onNodeWithText(activity.getString(R.string.battery_history)).performClick()
        compose.onNodeWithText("30 天").performClick()
        val visible = activity.getString(R.string.show_battery_history)
        compose.onNodeWithText(visible).performClick()
        compose.runOnIdle {
            assertEquals(30, preferences.value.batteryHistoryDays)
            assertFalse(preferences.value.showBatteryHistory)
        }
        compose.onNodeWithText(visible).performClick()
        compose.runOnIdle {
            assertTrue(preferences.value.showBatteryHistory)
            assertEquals(30, preferences.value.batteryHistoryDays)
        }
    }

    @Test fun materialPauseChoiceHidesVolumeControls() = checkConversation(DesignSystem.Material)

    @Test fun applePauseChoiceHidesVolumeControls() = checkConversation(DesignSystem.Apple)

    private fun checkConversation(system: DesignSystem) {
        val settings = mutableStateOf(AppleSettings())
        render(system) {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                ConversationControls(settings.value) { transform -> settings.value = transform(settings.value) }
            }
        }
        val activity = controller.get()
        val label = activity.getString(R.string.conversation_initial, 43)
        compose.onNodeWithText(label).performScrollTo().assertIsDisplayed()
        compose.onNodeWithText(activity.getString(R.string.conversation_awareness_pause_music))
            .performScrollTo().performClick()
        compose.runOnIdle { assertTrue(settings.value.conversationAwarenessPauseMusicEnabled) }
        compose.onNodeWithText(label).assertDoesNotExist()
    }
}
