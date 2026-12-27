// SPDX-License-Identifier: GPL-3.0-or-later
package me.kavishdevar.librepods.presentation.components.apple

import android.app.Application
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.unit.dp
import me.kavishdevar.librepods.R
import me.kavishdevar.librepods.core.devices.AirPodsModel
import me.kavishdevar.librepods.core.devices.AirPodsSpecs
import me.kavishdevar.librepods.core.devices.AppleMetadata
import me.kavishdevar.librepods.core.devices.ModelReport
import me.kavishdevar.librepods.data.app.DesignSystem
import me.kavishdevar.librepods.presentation.ComposeScreenTest
import me.kavishdevar.librepods.presentation.assertReadableText
import me.kavishdevar.librepods.presentation.saveSnapshot
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [33, 37], qualifiers = "w390dp-h800dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class AboutCardTest : ComposeScreenTest() {
    private var metadata by mutableStateOf(AppleMetadata(
        modelNumber = "A3049", modelName = "AirPods Pro", version3 = "9A348",
        serialNumber = "PAIR-SAMPLE", leftSerialNumber = "LEFT-SAMPLE", rightSerialNumber = "RIGHT-SAMPLE"
    ))
    private var session by mutableStateOf<Long?>(8L)
    private var report by mutableStateOf<ModelReport?>(ModelReport(8, "A3049"))
    private var firmware = 0
    private val field get() = compose.onNode(hasSetTextAction())
    private val dialog get() = compose.onNode(isDialog())

    private fun show(design: DesignSystem = DesignSystem.Material, scale: Float = 1f) = render(design, scale) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(16.dp)) {
            AboutCard(metadata, report, session) { firmware++ }
        }
    }

    private fun hidden() {
        for (text in listOf("PAIR-SAMPLE", "LEFT-SAMPLE", "RIGHT-SAMPLE")) {
            compose.onNodeWithText(text).assertDoesNotExist()
        }
    }

    @Test fun displaysTheReportSourceAndComparesThePrintedNumberWithoutChangingFirmwareOrIdentity() {
        show()
        hidden()
        val label = host.get().getString(R.string.model_report_live, "A3049")
        compose.onNodeWithText(label).assertIsDisplayed()
        snapshot("about-live")
        row(R.string.model_number).performClick()
        hidden()
        field.performTextReplacement("A3441")
        row(R.string.model_differs).assertIsDisplayed()
        compose.onNodeWithText(AirPodsSpecs.getSpec(AirPodsModel.AIRPODS_5_WCC).name).assertIsDisplayed()
        dialog.saveSnapshot("about-differs")
        field.performTextReplacement("a3047")
        row(R.string.model_related).assertIsDisplayed()
        field.performTextReplacement("3049")
        row(R.string.model_agrees).assertIsDisplayed()
        field.performTextReplacement("304900000000000000000")
        row(R.string.model_agrees).assertDoesNotExist()
        row(R.string.model_format).assertIsDisplayed()
        row(android.R.string.ok).performClick()
        dialog.assertDoesNotExist()
        row(R.string.model_number).performClick()
        row(R.string.model_format).assertIsDisplayed()
        row(android.R.string.ok).performClick()
        compose.onNodeWithText(label).assertIsDisplayed()
        compose.onNodeWithText("9A348").performClick()
        assertEquals(1, firmware)
    }

    @Test fun onlyExplicitRevealShowsSerialsAndPauseOrReconnectConcealsThem() {
        show()
        hidden()
        row(R.string.reveal_serials).performClick()
        compose.onNodeWithText("PAIR-SAMPLE").assertIsDisplayed()
        compose.onNodeWithText("LEFT-SAMPLE").assertIsDisplayed()
        compose.onNodeWithText("RIGHT-SAMPLE").assertIsDisplayed()
        host.pause().resume()
        hidden()
        dialog.assertDoesNotExist()
        row(R.string.reveal_serials).performClick()
        compose.runOnIdle { session = 9 }
        hidden()
        dialog.assertDoesNotExist()
        compose.onNodeWithText(host.get().getString(R.string.model_report_saved, "A3049")).assertIsDisplayed()
        compose.runOnIdle { report = ModelReport(9, "A3049") }
        compose.onNodeWithText(host.get().getString(R.string.model_report_live, "A3049")).assertIsDisplayed()
    }

    @Test
    @Config(qualifiers = "zh-rCN-w360dp-h740dp-night-xhdpi")
    fun savedMaxSuppressesOldBudSerialsButKeepsTheMainNumberAndLaterClearsIt() {
        metadata = metadata.copy(modelNumber = "A3454")
        show(DesignSystem.Apple)
        compose.onNodeWithText("AirPods Max 2").assertIsDisplayed()
        compose.onNodeWithText(host.get().getString(R.string.model_report_saved, "A3454")).assertIsDisplayed()
        snapshot("about-max-zh")
        row(R.string.reveal_serials).performClick()
        compose.onNodeWithText("PAIR-SAMPLE").assertIsDisplayed()
        compose.onNodeWithText("LEFT-SAMPLE").assertDoesNotExist()
        compose.onNodeWithText("RIGHT-SAMPLE").assertDoesNotExist()
        compose.runOnIdle { metadata = metadata.copy(serialNumber = "") }
        hidden()
        dialog.assertDoesNotExist()
        row(R.string.reveal_serials).assertDoesNotExist()
        row(R.string.model_number).performClick()
        field.performTextReplacement("Ａ３１８４")
        row(R.string.model_differs).assertIsDisplayed().assertReadableText()
        dialog.saveSnapshot("about-max-check-zh")
    }

    @Test
    @Config(qualifiers = "de-rDE-w320dp-h600dp-xhdpi", fontScale = 2f)
    fun missingReportStillAllowsOfflineLookupWithDoubleFonts() {
        metadata = AppleMetadata()
        report = null
        session = null
        show(DesignSystem.Apple, 2f)
        row(R.string.model_report_missing).performScrollTo().assertIsDisplayed()
        row(R.string.reveal_serials).assertDoesNotExist()
        snapshot("about-missing-de")
        row(R.string.model_number).performScrollTo().performClick()
        field.performScrollTo()
        dialog.saveSnapshot("about-entry-de")
        field.performScrollTo().performTextReplacement("9999")
        row(R.string.model_unlisted).performScrollTo().assertIsDisplayed()
        field.performScrollTo().performTextReplacement("a3441")
        compose.onNodeWithText("A3441").performScrollTo().assertIsDisplayed()
        row(R.string.model_differs).assertDoesNotExist()
        row(android.R.string.ok).performScrollTo().assertIsDisplayed()
        dialog.saveSnapshot("about-offline-de")
        row(android.R.string.ok).performClick()
        dialog.assertDoesNotExist()
        compose.onNodeWithText("A3441").assertDoesNotExist()
    }
}
