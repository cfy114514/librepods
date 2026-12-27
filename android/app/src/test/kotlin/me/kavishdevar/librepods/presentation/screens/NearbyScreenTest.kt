package me.kavishdevar.librepods.presentation.screens

import android.app.Application
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.flow.MutableSharedFlow
import me.kavishdevar.librepods.R
import me.kavishdevar.librepods.core.bluetooth.ble.BLEManager.ScanStatus
import me.kavishdevar.librepods.core.bluetooth.ble.NearbyReadings
import me.kavishdevar.librepods.core.bluetooth.ble.NearbySignal
import me.kavishdevar.librepods.core.bluetooth.ble.NearbySignal.Trend
import me.kavishdevar.librepods.core.devices.AirPodsModel
import me.kavishdevar.librepods.core.devices.AirPodsSpecs
import me.kavishdevar.librepods.data.app.DesignSystem
import me.kavishdevar.librepods.presentation.ComposeScreenTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowSystemClock
import java.time.Duration
import java.time.LocalDateTime
import java.time.ZoneId

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [Config.OLDEST_SDK, 37], qualifiers = "w360dp-h760dp-hdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class NearbyScreenTest : ComposeScreenTest() {
    private val scan = mutableStateOf<ScanStatus?>(ScanStatus.LISTENING)
    private val enabled = mutableStateOf(true)
    private val visible = mutableStateOf(true)
    private val reports = mutableStateOf(MutableSharedFlow<NearbyReadings>(extraBufferCapacity = 1))
    private var left = 0
    private var settings = 0
    private val feedback = mutableListOf<HapticFeedbackType>()
    private val haptics = object : HapticFeedback {
        override fun performHapticFeedback(hapticFeedbackType: HapticFeedbackType) {
            feedback.add(hapticFeedbackType)
        }
    }

    private fun meter(label: Int) =
        compose.onNode(hasText(host.get().getString(label)) and !hasClickAction())

    private fun option(label: Int) =
        compose.onNode(hasText(host.get().getString(label)) and hasClickAction())

    private fun ticks() = feedback.count { it == HapticFeedbackType.SegmentTick }

    private fun show(
        design: DesignSystem = DesignSystem.Material,
        model: AirPodsModel = AirPodsModel.AIRPODS_PRO_3,
        fontScale: Float = 1f,
        name: String = "Jun’s AirPods"
    ) {
        render(design, fontScale) {
            if (visible.value) {
                CompositionLocalProvider(LocalHapticFeedback provides haptics) {
                    NearbyScreen(name, AirPodsSpecs.getSpec(model), reports.value, enabled.value, scan.value,
                        navigateBack = { visible.value = false; left++ }, openBluetooth = { settings++ })
                }
            }
        }
    }

    private fun change(action: () -> Unit) {
        compose.runOnIdle(action)
        compose.waitForIdle()
    }

    private fun send(buds: NearbySignal?, case: NearbySignal? = null) = change {
        assertTrue(reports.value.tryEmit(NearbyReadings(buds, case)))
    }

    private fun subscribers(count: Int) = compose.runOnIdle {
        assertEquals(count, reports.value.subscriptionCount.value)
    }

    @Test @Config(qualifiers = "zh-rCN-w360dp-h760dp-hdpi")
    fun metersExpireIndependentlyAndLeavingStopsTheOnlySubscription() {
        show(name = "书房的 AirPods")
        subscribers(1)
        meter(R.string.buds).assertIsDisplayed()
        meter(R.string.case_alt).assertIsDisplayed()
        send(NearbySignal(-46, Trend.STRONGER), NearbySignal(-76, Trend.WEAKER))
        compose.onNodeWithText("-46 dBm").assertIsDisplayed()
        compose.onNodeWithText("-76 dBm").assertIsDisplayed()
        row(R.string.nearby_stronger).assertIsDisplayed()
        row(R.string.nearby_weaker).assertIsDisplayed()
        snapshot("nearby-both")
        send(null, NearbySignal(-77, Trend.STEADY))
        compose.onNodeWithText("-46 dBm").assertDoesNotExist()
        compose.onNodeWithText("-76 dBm").assertDoesNotExist()
        row(R.string.nearby_waiting).assertIsDisplayed()
        row(R.string.nearby_steady).assertIsDisplayed()
        compose.onNodeWithContentDescription(host.get().getString(R.string.back)).performClick()
        assertEquals(1, left)
        subscribers(0)
        send(NearbySignal(-19, Trend.STRONGER))
        change { visible.value = true }
        subscribers(1)
        compose.onNodeWithText("dBm", substring = true).assertDoesNotExist()
    }

    @Test @Config(qualifiers = "zh-rCN-w360dp-h760dp-hdpi")
    fun expirationShowsOnlyTheLastRadioTimeAndNeverRestoresItAfterPause() {
        show(name = "书房的 AirPods")
        val stamp = LocalDateTime.of(2026, 6, 12, 10, 18, 47)
            .atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        val strong = NearbySignal(-64, Trend.STRONGER)
        send(strong, strong)
        option(R.string.buds).performScrollTo().performClick()
        val prefix = host.get().getString(R.string.nearby_last_signal, "").trim()
        val time = compose.onNodeWithText(prefix, substring = true, useUnmergedTree = true)
        time.assertDoesNotExist()
        ShadowSystemClock.advanceBy(Duration.ofSeconds(5))
        change {
            assertTrue(reports.value.tryEmit(NearbyReadings(case = strong, lastEarbudsAtMillis = stamp)))
        }
        time.performScrollTo().assertIsDisplayed()
        val text = time.fetchSemanticsNode().config[SemanticsProperties.Text].single().text
        assertTrue(text, "10:18:47" in text)
        compose.onNodeWithText("-64 dBm").assertExists()
        assertEquals(0, ticks())
        snapshot("nearby-signal-gap")
        send(strong)
        time.assertDoesNotExist()
        change { assertTrue(reports.value.tryEmit(NearbyReadings(lastCaseAtMillis = stamp))) }
        time.assertExists()
        compose.onNodeWithText("dBm", substring = true).assertDoesNotExist()
        host.pause()
        compose.waitForIdle()
        host.resume()
        compose.waitForIdle()
        time.assertDoesNotExist()
        option(R.string.off).assertIsSelected()
    }

    @Test fun hapticsFollowOnlyNewGainsForTheChosenSource() {
        show()
        option(R.string.off).assertIsSelected()
        val strong = NearbySignal(-60, Trend.STRONGER)
        send(strong, strong)
        assertEquals(emptyList<HapticFeedbackType>(), feedback)
        option(R.string.buds).assertHeightIsAtLeast(48.dp).performClick().assertIsSelected()
        option(R.string.off).assertIsNotSelected()
        option(R.string.buds).performClick()
        send(strong, NearbySignal(-39, Trend.STRONGER))
        assertEquals(listOf(HapticFeedbackType.ContextClick), feedback)
        send(NearbySignal(-54, Trend.STRONGER), strong)
        assertEquals(1, ticks())
        ShadowSystemClock.advanceBy(Duration.ofSeconds(2))
        option(R.string.case_alt).performClick().assertIsSelected()
        option(R.string.buds).assertIsNotSelected()
        send(NearbySignal(-38, Trend.STRONGER), strong)
        assertEquals(1, ticks())
        send(null, NearbySignal(-51, Trend.WEAKER))
        send(null, NearbySignal(-45, Trend.STRONGER))
        assertEquals(2, ticks())
        snapshot("nearby-selected-case")
        option(R.string.off).performClick().assertIsSelected()
        ShadowSystemClock.advanceBy(Duration.ofSeconds(2))
        send(strong, NearbySignal(-28, Trend.STRONGER))
        assertEquals(2, ticks())
        subscribers(1)
    }

    @Test fun pausingDisarmsHapticsAndScannerChangesRequireFreshOptIn() {
        show(DesignSystem.Apple)
        option(R.string.buds).performClick()
        host.pause()
        compose.waitForIdle()
        subscribers(0)
        val stronger = NearbySignal(-47, Trend.STRONGER)
        send(stronger)
        host.resume()
        compose.waitForIdle()
        option(R.string.off).assertIsSelected()
        send(stronger)
        option(R.string.case_alt).performClick()
        change { scan.value = ScanStatus.RETRYING }
        subscribers(0)
        option(R.string.off).assertDoesNotExist()
        change { scan.value = ScanStatus.LISTENING }
        option(R.string.off).assertIsSelected()
        option(R.string.case_alt).performClick()
        change { reports.value = MutableSharedFlow(extraBufferCapacity = 1) }
        option(R.string.off).assertIsSelected()
        send(stronger, stronger)
        assertEquals(0, ticks())
    }

    @Test fun aCaseDiscoveredOnAnUnknownModelRemainsSelectableWhileWaiting() {
        show(model = AirPodsModel.UNKNOWN)
        option(R.string.case_alt).assertDoesNotExist()
        send(null, NearbySignal(-84, Trend.SAMPLING))
        option(R.string.case_alt).performClick()
        send(null)
        meter(R.string.case_alt).assertIsDisplayed()
        option(R.string.case_alt).assertIsSelected()
        send(null, NearbySignal(-56, Trend.SAMPLING))
        assertEquals(0, ticks())
        send(null, NearbySignal(-48, Trend.STRONGER))
        assertEquals(1, ticks())
    }

    @Test fun pausingAndReplacingTheDeviceClearReadingsEvenWithTheSameDisplayName() {
        show()
        subscribers(1)
        send(NearbySignal(-48, Trend.SAMPLING))
        row(R.string.nearby_measuring).assertIsDisplayed()
        host.pause()
        compose.waitForIdle()
        subscribers(0)
        send(NearbySignal(-56, Trend.WEAKER))
        host.resume()
        compose.waitForIdle()
        subscribers(1)
        compose.onNodeWithText("dBm", substring = true).assertDoesNotExist()
        send(NearbySignal(-61, Trend.STRONGER))
        val previous = reports.value
        change { reports.value = MutableSharedFlow(extraBufferCapacity = 1) }
        assertEquals(0, previous.subscriptionCount.value)
        subscribers(1)
        compose.onNodeWithText("dBm", substring = true).assertDoesNotExist()
    }

    @Test fun unavailableBluetoothOffersRecoveryAndDoesNotKeepTheLastSignal() {
        show()
        send(null, NearbySignal(-41, Trend.STRONGER))
        change { enabled.value = false }
        subscribers(0)
        compose.onNodeWithText("dBm", substring = true).assertDoesNotExist()
        row(R.string.devices_bluetooth_off).assertIsDisplayed()
        row(R.string.connection_health_bluetooth_settings).performClick()
        assertEquals(1, settings)
        for ((state, hint) in listOf(
            null to R.string.support_service,
            ScanStatus.STOPPED to R.string.support_scan_unavailable,
            ScanStatus.STARTING to R.string.connection_health_starting,
            ScanStatus.RETRYING to R.string.support_scan_retry,
            ScanStatus.PAUSED to R.string.nearby_paused,
            ScanStatus.UNAVAILABLE to R.string.support_scan_unavailable
        )) {
            change {
                enabled.value = true
                scan.value = state
            }
            subscribers(0)
            row(hint).assertIsDisplayed()
            row(R.string.buds).assertDoesNotExist()
        }
        change { scan.value = ScanStatus.LISTENING }
        subscribers(1)
        compose.onNodeWithText("dBm", substring = true).assertDoesNotExist()
    }

    @Test @Config(qualifiers = "de-w320dp-h604dp-night-hdpi")
    fun maxUsesOneMeterAndLargeTextCanReachTheExplanation() {
        show(DesignSystem.Apple, AirPodsModel.AIRPODS_MAX_USBC, 2f, "Kopfhörer im Wohnzimmer")
        send(NearbySignal(-105, Trend.STEADY), NearbySignal(-66, Trend.STRONGER))
        row(R.string.case_alt).assertDoesNotExist()
        compose.onNodeWithText("-66 dBm").assertDoesNotExist()
        meter(R.string.headphones).assertIsDisplayed()
        compose.onNodeWithText("-105 dBm").performScrollTo().assertIsDisplayed()
        snapshot("nearby-max-large")
        option(R.string.headphones).performScrollTo().assertIsDisplayed().performClick().assertIsSelected()
        snapshot("nearby-max-feedback")
        row(R.string.nearby_quiet).assertDoesNotExist()
        row(R.string.nearby_quiet_headset).performScrollTo().assertIsDisplayed()
    }

    @Test @Config(qualifiers = "fr-w800dp-h460dp-land-night-hdpi")
    fun widePanelKeepsBothReadingsSideBySide() {
        show(DesignSystem.Apple)
        send(NearbySignal(-61, Trend.STEADY), NearbySignal(-89, Trend.SAMPLING))
        val buds = meter(R.string.buds).assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        val case = meter(R.string.case_alt).assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        assertTrue(buds.right <= case.left)
        assertEquals(buds.top, case.top, 1f)
        snapshot("nearby-wide")
    }
}
