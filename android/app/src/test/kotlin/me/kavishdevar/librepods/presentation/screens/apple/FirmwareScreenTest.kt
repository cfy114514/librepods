package me.kavishdevar.librepods.presentation.screens.apple

import android.app.Application
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.UriHandler
import androidx.compose.ui.test.*
import me.kavishdevar.librepods.R
import me.kavishdevar.librepods.core.devices.AppleMetadata
import me.kavishdevar.librepods.data.app.DesignSystem
import me.kavishdevar.librepods.presentation.AccessoryScreenTest
import me.kavishdevar.librepods.presentation.TestAppleSettings
import me.kavishdevar.librepods.presentation.assertReadableText
import me.kavishdevar.librepods.presentation.viewmodel.AppleUiState
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(ControlsTestRunner::class)
@Config(application = Application::class, sdk = [33, 37], qualifiers = "w360dp-h740dp-hdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class FirmwareScreenTest : AccessoryScreenTest() {
    private val info = AppleMetadata(
        modelName = "AirPods Pro 3", modelNumber = "A3063",
        version1 = "90.3388000000000000.1786", version2 = "90.3388000000000000.1787", version3 = "9442752"
    )

    @Test fun aboutShowsTheDecodedNameWithoutRequiringANetworkOrControlRequest() {
        val pair = device("Buds")
        val metadata = info.copy(model = pair.metadata.value.model)
        render {
            TestAppleSettings(AppleUiState(metadata = metadata),
                pair, session = 7) { error("Opening settings must not write") }
        }
        compose.onNode(hasScrollToIndexAction()).performScrollToKey("about")
        compose.onNodeWithText("9A348").performScrollTo().assertIsDisplayed()
    }

    @Test fun unrecognizedOrMissingReportsNeverInventAVersionOrRepeatAKnownBuild() {
        val metadata = mutableStateOf(AppleMetadata())
        render { FirmwareScreen(metadata.value) {} }
        row(R.string.firmware_unrecognized).assertIsDisplayed()
        row(R.string.firmware_report).assertDoesNotExist()
        compose.runOnIdle { metadata.value = info.copy(version3 = "944275") }
        row(R.string.firmware_unrecognized).assertIsDisplayed()
        compose.onNodeWithText("944275").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("9A348").assertDoesNotExist()
        compose.runOnIdle { metadata.value = AppleMetadata(version3 = "9A348") }
        row(R.string.firmware_unrecognized).assertDoesNotExist()
        row(R.string.firmware_decoded).assertDoesNotExist()
        compose.onAllNodesWithText("9A348").assertCountEquals(1)
    }

    @Test fun onlyAnExplicitTapOpensTheFixedSupportAddressWithNoDeviceInformation() {
        val opened = mutableListOf<String>()
        val address = "https://support.apple.com/106340"
        val handler = object : UriHandler {
            override fun openUri(uri: String) {
                opened.add(uri)
                if (opened.size == 1) throw IllegalArgumentException("No browser")
            }
        }
        render(DesignSystem.Apple) {
            CompositionLocalProvider(LocalUriHandler provides handler) {
                FirmwareScreen(info.copy(name = "Private", serialNumber = "Personal")) {}
            }
        }
        snapshot("firmware-apple")
        row(R.string.firmware_decoded).assertIsDisplayed()
        assertTrue(opened.isEmpty())
        row(R.string.firmware_notes).performClick()
        compose.onNodeWithText(address).assertIsDisplayed()
        row(R.string.firmware_notes).performClick()
        compose.onNodeWithText(address).assertDoesNotExist()
        assertEquals(listOf(address, address), opened)
    }

    @Test @Config(qualifiers = "zh-rCN-w320dp-h454dp-hdpi")
    fun shortAppleWindowRetainsTheRawNumber() = verify(DesignSystem.Apple, 2f)

    @Test @Config(qualifiers = "de-w320dp-h454dp-hdpi")
    fun shortMaterialWindowRetainsTheRawNumber() = verify(DesignSystem.Material, 2f)

    private fun verify(theme: DesignSystem, scale: Float) {
        val metadata = mutableStateOf(info)
        render(theme, scale) { FirmwareScreen(metadata.value) {} }
        snapshot("firmware-large-$theme")
        for (raw in listOf(info.version3, info.version1, info.version2, "9A348")) {
            val field = compose.onNodeWithText(raw, useUnmergedTree = true)
            field.performScrollTo().assertIsDisplayed()
            field.assertReadableText(raw)
            if (raw == info.version2) snapshot("firmware-raw-$theme")
        }
        compose.runOnIdle { metadata.value = AppleMetadata(version3 = "8454800") }
        compose.onNodeWithText("9A348").assertDoesNotExist()
        compose.onNodeWithText(info.version3).assertDoesNotExist()
        compose.onNodeWithText("8B41").performScrollTo().assertIsDisplayed()
    }
}
