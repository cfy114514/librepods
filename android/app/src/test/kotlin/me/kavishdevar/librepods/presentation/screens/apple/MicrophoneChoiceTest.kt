package me.kavishdevar.librepods.presentation.screens.apple

import android.app.Application
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.*
import me.kavishdevar.librepods.R
import me.kavishdevar.librepods.core.bluetooth.aacp.ControlRequest
import me.kavishdevar.librepods.core.bluetooth.aacp.ControlUpdate
import me.kavishdevar.librepods.core.bluetooth.aacp.ControlUpdateStatus
import me.kavishdevar.librepods.core.bluetooth.aacp.MicrophoneMode
import me.kavishdevar.librepods.core.bluetooth.aacp.MicrophoneReport
import me.kavishdevar.librepods.core.bluetooth.aacp.types.ControlCommandIdentifier
import me.kavishdevar.librepods.core.devices.AppleState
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
class MicrophoneChoiceTest : AccessoryScreenTest() {
    private val id = ControlCommandIdentifier.MIC_MODE

    @Test fun missingOrCachedModeMustNotClaimToBeTheLiveSelection() {
        val pair = device("AirPods Pro")
        val metadata = pair.metadata.value
        val report = mutableStateOf(AppleState())
        render {
            TestAppleSettings(AppleUiState(state = report.value, metadata = metadata),
                pair, session = 7) { error("Opening settings must not write") }
        }
        compose.onNode(hasScrollToIndexAction()).performScrollToKey("microphoneState")
        row(R.string.microphone_mode).assertIsDisplayed()
        row(R.string.microphone_automatic).assertDoesNotExist()
        for (raw in listOf(byteArrayOf(0), byteArrayOf(1), byteArrayOf(2), byteArrayOf(0x78), byteArrayOf(1, 2))) {
            report.value = AppleState(controlStates = mapOf(id to raw))
            row(R.string.microphone_mode).assertIsDisplayed()
            row(R.string.microphone_automatic).assertDoesNotExist()
            row(R.string.microphone_always_right).assertDoesNotExist()
            row(R.string.microphone_always_left).assertDoesNotExist()
            row(R.string.microphone_unreported).assertIsDisplayed()
        }
        for (mode in MicrophoneMode.entries) {
            report.value = AppleState(microphoneReport = MicrophoneReport(7, mode))
            row(mode.label).assertIsDisplayed()
            report.value = AppleState(microphoneReport = MicrophoneReport(8, mode))
            row(R.string.microphone_unreported).assertIsDisplayed()
        }
    }

    @Test fun tappingTheAlreadySelectedSideDoesNotWrite() {
        val writes = mutableListOf<Int>()
        render(DesignSystem.Material) {
            MicrophoneSettingsScreen(null, 7, MicrophoneMode.RIGHT, null) { _, _, mode ->
                writes += requireNotNull(mode).value.toInt()
            }
        }
        row(R.string.microphone_always_right).assertIsSelected().assertIsNotEnabled().performClick()
        compose.waitForIdle()
        assertEquals(emptyList<Int>(), writes)
    }

    @Test fun noReportAllowsExplicitSelectionAndRefreshButNoAutomaticChanges() {
        val requests = mutableListOf<Triple<Long, MicrophoneMode?, MicrophoneMode?>>()
        val session = mutableStateOf<Long?>(7)
        val report = mutableStateOf<MicrophoneMode?>(null)
        val update = mutableStateOf<ControlUpdate?>(null)
        val read = ControlRequest.Microphone()
        val left = MicrophoneMode.LEFT
        val right = MicrophoneMode.RIGHT
        render(DesignSystem.Apple) {
            MicrophoneSettingsScreen(null, session.value, report.value, update.value) { owner, old, mode ->
                requests.add(Triple(owner, old, mode))
            }
        }
        row(R.string.microphone_no_report).assertIsDisplayed()
        MicrophoneMode.entries.forEach { row(it.label).assertIsNotSelected().assertIsEnabled() }
        snapshot("microphone-apple-unknown")
        assertTrue(requests.isEmpty())
        row(R.string.control_request).performClick()
        assertEquals(listOf(Triple(7L, null, null)), requests)
        update.value = ControlUpdate(7, ControlUpdateStatus.WAITING, read)
        row(R.string.control_request).assertIsNotEnabled()
        row(right.label).assertIsNotEnabled()
        update.value = ControlUpdate(7, ControlUpdateStatus.NO_REPLY, read)
        row(right.label).assertIsEnabled().performClick()
        assertEquals(Triple(7L, null, right), requests.last())
        update.value = ControlUpdate(7, ControlUpdateStatus.WAITING, ControlRequest.Microphone(right))
        MicrophoneMode.entries.forEach { row(it.label).assertIsNotSelected().assertIsNotEnabled() }
        report.value = right
        update.value = update.value?.copy(status = ControlUpdateStatus.RECEIVED)
        row(right.label).assertIsSelected()
        row(left.label).assertIsEnabled().performClick()
        assertEquals(Triple(7L, right, left), requests.last())
        update.value = ControlUpdate(7, ControlUpdateStatus.WAITING, ControlRequest.Microphone(left))
        row(right.label).assertIsSelected()
        row(left.label).assertIsNotSelected()
        session.value = null
        report.value = null
        row(R.string.not_connected).assertIsDisplayed()
        row(R.string.control_request).assertDoesNotExist()
        MicrophoneMode.entries.forEach { row(it.label).assertIsNotSelected().assertIsNotEnabled() }
        session.value = 11
        row(left.label).assertIsEnabled()
        row(R.string.microphone_no_report).assertIsDisplayed()
        assertEquals(3, requests.size)
    }

    @Test @Config(qualifiers = "zh-rCN-w320dp-h640dp-hdpi")
    fun largeChineseTextKeepsTheLastReportedChoiceAndFailedRequestDistinct() {
        val update = mutableStateOf(ControlUpdate(7, ControlUpdateStatus.WAITING,
            ControlRequest.Microphone(MicrophoneMode.AUTOMATIC)))
        render(DesignSystem.Material, 2f) {
            MicrophoneSettingsScreen(null, 7, MicrophoneMode.LEFT, update.value) { _, _, _ -> error("Unwanted write") }
        }
        val automatic = host.get().getString(R.string.microphone_automatic)
        fun hint(id: Int) = compose.onNodeWithText(host.get().getString(id, automatic))
        row(R.string.microphone_always_left).assertIsSelected()
        row(R.string.microphone_automatic).assertIsNotSelected()
        hint(R.string.microphone_waiting).performScrollTo().assertIsDisplayed()
        snapshot("microphone-material-waiting-zh")
        compose.onNodeWithText(host.get().getString(R.string.microphone_always_left), useUnmergedTree = true)
            .assertReadableText("Last reported microphone while waiting")
        update.value = update.value.copy(status = ControlUpdateStatus.NO_REPLY)
        row(R.string.microphone_always_left).assertIsSelected()
        row(R.string.microphone_automatic).assertIsNotSelected()
        row(R.string.control_request).performScrollTo().assertIsDisplayed().assertIsEnabled()
        hint(R.string.microphone_unconfirmed).assertIsDisplayed()
        snapshot("microphone-material-no-reply-zh")
        compose.onNodeWithText(host.get().getString(R.string.microphone_always_left), useUnmergedTree = true)
            .assertReadableText("Last reported microphone after timeout")
        update.value = update.value.copy(status = ControlUpdateStatus.NOT_SENT)
        row(R.string.control_request_unsent).performScrollTo().assertIsDisplayed()
    }
}
