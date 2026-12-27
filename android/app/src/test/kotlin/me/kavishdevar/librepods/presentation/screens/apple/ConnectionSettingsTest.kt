package me.kavishdevar.librepods.presentation.screens.apple

import android.app.Application
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Surface
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.dp
import me.kavishdevar.librepods.R
import me.kavishdevar.librepods.data.app.DesignSystem
import me.kavishdevar.librepods.presentation.ComposeScreenTest
import me.kavishdevar.librepods.presentation.components.apple.ConnectionSettings
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [33, 37], qualifiers = "w320dp-h690dp-hdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ConnectionSettingsTest : ComposeScreenTest() {
    @Test fun changingDetectionKeepsTheAudioPreference() = verify(DesignSystem.Material, 1f)

    @Test
    @Config(qualifiers = "zh-rCN-w320dp-h690dp-hdpi")
    fun chineseAppleLayout() = verify(DesignSystem.Apple, 1.5f)

    @Test
    @Config(qualifiers = "de-rDE-w320dp-h650dp-hdpi")
    fun largeGermanText() = verify(DesignSystem.Material, 2f)

    private fun verify(design: DesignSystem, scale: Float) {
        val detection = mutableStateOf(false)
        val disconnect = mutableStateOf(true)
        val writes = mutableListOf<Boolean>()
        render(design, scale) {
            Surface {
                Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(14.dp)) {
                    ConnectionSettings(
                        automaticEarDetectionEnabled = detection.value,
                        onAutomaticEarDetectionChanged = { detection.value = it },
                        automaticConnectionEnabled = true,
                        onAutomaticConnectionChanged = { error("Wrong preference") },
                        disconnectWhenNotWearing = disconnect.value,
                        onDisconnectWhenNotWearingChanged = {
                            writes.add(it)
                            disconnect.value = it
                        },
                        navigateToProxConnectSettings = { error("Unexpected navigation") }
                    )
                }
            }
        }

        val activity = host.get()
        val title = activity.getString(R.string.disconnect_when_not_wearing)
        val inactive = activity.getString(
            R.string.disconnect_when_not_wearing_inactive, activity.getString(R.string.ear_detection)
        )
        val active = activity.getString(R.string.disconnect_when_not_wearing_description)
        val setting = compose.onNodeWithText(title)
        setting.performScrollTo().assertIsOn()
        assertFits(inactive)
        compose.onNodeWithText(active).assertDoesNotExist()
        snapshot("audio-inactive-$design-$scale")

        row(R.string.ear_detection).performScrollTo().performClick()
        compose.onNodeWithText(inactive).assertDoesNotExist()
        setting.performScrollTo().assertIsOn()
        assertFits(title)
        val details = assertFits(active)
        if (scale >= 1.5f) {
            // Supporting text should use the space below the switch, too.
            val width = setting.fetchSemanticsNode().boundsInRoot.width
            assertTrue("Description ${details.size.width} in $width", details.size.width > width * .85f)
        }
        snapshot("audio-active-$design-$scale")
        assertTrue(writes.isEmpty())

        setting.performClick().assertIsOff()
        row(R.string.ear_detection).performScrollTo().performClick()
        setting.performScrollTo().assertIsOff()
        assertFits(inactive)
        assertEquals(listOf(false), writes)
    }

    private fun assertFits(text: String): TextLayoutResult {
        val layouts = mutableListOf<TextLayoutResult>()
        compose.onNodeWithText(text, useUnmergedTree = true).performScrollTo().assertIsDisplayed()
            .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
        assertFalse(text, layouts.single().hasVisualOverflow)
        return layouts.single()
    }
}
