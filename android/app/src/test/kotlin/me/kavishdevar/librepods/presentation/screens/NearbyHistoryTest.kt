package me.kavishdevar.librepods.presentation.screens

import android.app.Application
import android.content.Context
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.*
import kotlinx.coroutines.flow.MutableSharedFlow
import me.kavishdevar.librepods.R
import me.kavishdevar.librepods.core.bluetooth.ble.BLEManager.ScanStatus
import me.kavishdevar.librepods.core.bluetooth.ble.NearbyReadings
import me.kavishdevar.librepods.core.bluetooth.ble.NearbySignal
import me.kavishdevar.librepods.core.devices.AirPodsModel
import me.kavishdevar.librepods.core.devices.AirPodsSpecs
import me.kavishdevar.librepods.core.devices.AppleDevice
import me.kavishdevar.librepods.core.devices.ConnectionState
import me.kavishdevar.librepods.data.app.DesignSystem
import me.kavishdevar.librepods.presentation.AccessoryScreenTest
import me.kavishdevar.librepods.presentation.assertReadableText
import me.kavishdevar.librepods.presentation.screens.apple.ControlsTestRunner
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(ControlsTestRunner::class)
@Config(application = Application::class, sdk = [33, 37], qualifiers = "w360dp-h760dp-hdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class NearbyHistoryTest : AccessoryScreenTest() {
    private val app = RuntimeEnvironment.getApplication()
    private val model = AirPodsModel.AIRPODS_PRO_3
    private val signal = MutableSharedFlow<NearbyReadings>(extraBufferCapacity = 1)
    private val scan = mutableStateOf<ScanStatus?>(ScanStatus.UNAVAILABLE)

    private fun pair(): AppleDevice {
        val now = System.currentTimeMillis()
        app.getSharedPreferences("battery_history_0200000000ED", Context.MODE_PRIVATE).edit()
            .putString("address", "02:00:00:00:00:ED").putInt("version", 1)
            .putInt("level_4", 0).putLong("seen_4", now)
            .putInt("level_2", 59).putLong("seen_2", now - 2 * 86_400_000L)
            .putInt("level_8", 31).putLong("seen_8", now - 70_000L)
            .apply()
        return device("Jun", model, ConnectionState.DISCONNECTED, slot = 0xED).also { it.history(true) }
    }

    private fun AppleDevice.history(show: Boolean, days: Int = 1) {
        loadInitialState(state.value, settings.value.copy(showBatteryHistory = show, batteryHistoryDays = days),
            metadata.value)
    }

    private fun show(peer: AppleDevice, theme: DesignSystem, scale: Float = 1f): () -> Unit {
        val selected = mutableStateOf(peer)
        val other = device("B", model, ConnectionState.DISCONNECTED, slot = 0xEF)
        other.history(true)
        render(theme, scale) {
            val device = selected.value
            NearbyScreen(
                if (device === peer) "Jun" else "B", AirPodsSpecs.getSpec(model), signal, true, scan.value,
                navigateBack = {}, openBluetooth = {},
                history = reportedBatteries(device)
            )
        }
        compose.waitUntil(5_000) { peer.aacp.historicalReadings(1).first().historical }
        return { selected.value = other }
    }

    private fun value(percent: Int) = compose.onNodeWithText(
        app.getString(R.string.battery_history_reading, percent, "").substringBefore('·').trim(),
        substring = true, useUnmergedTree = true
    )

    @Test @Config(qualifiers = "zh-rCN-w360dp-h760dp-hdpi")
    fun offlineHistoryHonorsPairVisibilityAgeAndZeroWithoutListening() {
        val pair = pair()
        val switch = show(pair, DesignSystem.Material)
        row(R.string.connection_health_bluetooth_settings).assertIsDisplayed()
        row(R.string.battery_history).assertIsDisplayed()
        value(0).assertIsDisplayed()
        value(31).assertIsDisplayed()
        value(59).assertDoesNotExist()
        assertEquals(0, signal.subscriptionCount.value)
        snapshot("nearby-history-zh")
        host.pause()
        compose.waitForIdle()
        value(31).assertDoesNotExist()
        host.resume()
        compose.waitForIdle()
        value(31).assertIsDisplayed()
        compose.runOnIdle { pair.history(true, days = 7) }
        value(59).assertIsDisplayed()
        compose.runOnIdle { pair.history(false) }
        row(R.string.battery_history).assertDoesNotExist()
        value(31).assertDoesNotExist()
        compose.runOnIdle { pair.history(true) }
        value(31).assertIsDisplayed()
        compose.runOnIdle(switch)
        value(31).assertDoesNotExist()
        row(R.string.battery_history).assertDoesNotExist()
        assertEquals(0, signal.subscriptionCount.value)
    }

    @Test fun noMatchingReportLeavesNoEmptyCardAndNoStaleLiveSignal() {
        val peer = pair()
        peer.history(false)
        show(peer, DesignSystem.Material)
        row(R.string.battery_history).assertDoesNotExist()
        compose.onNodeWithText("dBm", substring = true).assertDoesNotExist()
        compose.runOnIdle { scan.value = ScanStatus.LISTENING }
        compose.onAllNodesWithText(app.getString(R.string.nearby_waiting)).assertCountEquals(2)
        compose.runOnIdle { peer.history(true) }
        value(0).performScrollTo().assertIsDisplayed()
        compose.runOnIdle { scan.value = ScanStatus.RETRYING }
        value(0).performScrollTo().assertIsDisplayed()
        assertEquals(0, signal.subscriptionCount.value)
        compose.onNodeWithText("dBm", substring = true).assertDoesNotExist()
    }

    @Test @Config(qualifiers = "de-rDE-w320dp-h640dp-hdpi")
    fun liveSignalsNeverTurnSavedBatteryLevelsIntoASignalOrRestartOnHistoryChanges() {
        scan.value = ScanStatus.LISTENING
        val peer = pair()
        show(peer, DesignSystem.Apple, scale = 1.5f)
        assertEquals(1, signal.subscriptionCount.value)
        compose.onAllNodesWithText(app.getString(R.string.nearby_waiting)).assertCountEquals(2)
        compose.runOnIdle {
            assertTrue(signal.tryEmit(NearbyReadings(earbuds = NearbySignal(-43, NearbySignal.Trend.STEADY))))
        }
        value(31).performScrollTo().assertIsDisplayed().assertReadableText()
        snapshot("nearby-history-large")
        compose.runOnIdle { peer.history(false) }
        value(31).assertDoesNotExist()
        compose.onNodeWithText("-43", substring = true).assertExists()
        assertEquals(1, signal.subscriptionCount.value)
        host.pause()
        compose.waitForIdle()
        assertEquals(0, signal.subscriptionCount.value)
        host.resume()
        compose.waitForIdle()
        compose.onNodeWithText("-43", substring = true).assertDoesNotExist()
    }
}
