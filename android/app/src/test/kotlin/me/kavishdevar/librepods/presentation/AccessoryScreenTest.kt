package me.kavishdevar.librepods.presentation

import android.bluetooth.BluetoothManager
import androidx.compose.runtime.Composable
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import me.kavishdevar.librepods.core.bluetooth.aacp.types.ControlCommandIdentifier
import me.kavishdevar.librepods.core.devices.AirPodsModel
import me.kavishdevar.librepods.core.devices.AppleDevice
import me.kavishdevar.librepods.core.devices.AppleMetadata
import me.kavishdevar.librepods.core.devices.AppleSettings
import me.kavishdevar.librepods.core.devices.AppleState
import me.kavishdevar.librepods.core.devices.Battery
import me.kavishdevar.librepods.core.devices.BatteryComponent
import me.kavishdevar.librepods.core.devices.BatterySource
import me.kavishdevar.librepods.core.devices.BatteryStatus
import me.kavishdevar.librepods.core.devices.ConnectionState
import me.kavishdevar.librepods.presentation.screens.apple.AppleSettingsScreen
import me.kavishdevar.librepods.presentation.viewmodel.AppleUiState
import org.junit.After
import org.robolectric.RuntimeEnvironment

/** Named peripherals backed by Robolectric's Bluetooth adapter, without opening a socket. */
abstract class AccessoryScreenTest : ComposeScreenTest() {
    private val peers = mutableListOf<AppleDevice>()

    protected fun device(
        name: String,
        model: AirPodsModel = AirPodsModel.AIRPODS_PRO_3,
        connection: ConnectionState = ConnectionState.CONNECTED,
        state: AppleState = AppleState(),
        slot: Int = peers.size,
        startupDispatcher: CoroutineDispatcher = Dispatchers.IO
    ): AppleDevice {
        val context = RuntimeEnvironment.getApplication()
        val adapter = context.getSystemService(BluetoothManager::class.java).adapter
        val address = "02:00:00:00:00:" + slot.toString(16).uppercase().padStart(2, '0')
        return AppleDevice(context, adapter, adapter.getRemoteDevice(address), connection, startupDispatcher).also {
            peers.add(it)
            it.loadInitialState(
                state, AppleSettings(showBatteryHistory = false),
                AppleMetadata(name = name, model = model, version3 = "9A348")
            )
        }
    }

    protected fun charge(component: BatteryComponent, level: Int, status: BatteryStatus = BatteryStatus.NOT_CHARGING) =
        Battery(component, level, status, BatterySource.AACP, 1_000)

    @After fun releasePeers() {
        peers.forEach { it.aacp.stopMonitoring() }
    }
}

@Composable
internal fun TestAppleSettings(
    state: AppleUiState,
    device: AppleDevice,
    navigateBack: (() -> Unit)? = null,
    rename: () -> Unit = {},
    session: Long? = device.aacp.sessionId,
    writeInt: ((ControlCommandIdentifier, Int) -> Unit)? = null,
    onWrite: () -> Unit
) {
    AppleSettingsScreen(
        uiState = state,
        controls = device.aacp,
        controlSession = session,
        applyScene = { onWrite() },
        setControlCommandInt = writeInt ?: { _, _ -> onWrite() },
        setControlCommandBoolean = { _, _ -> onWrite() },
        updateSettings = { onWrite() },
        disconnect = { onWrite() },
        navigateBack = navigateBack,
        navigateToRename = rename,
        navigateToHearingProtection = {},
        navigateToHearingAid = {},
        navigateToLeftLongPress = {},
        navigateToRightLongPress = {},
        navigateToPurchase = {},
        navigateToEqualizer = {},
        navigateToHeadTracking = {},
        navigateToAccessibility = {},
        navigateToVersion = {},
        navigateToCallControlScreen = {},
        navigateToMicrophoneSettings = {},
        navigateToRecordingScreen = {},
        timerSummary = null,
        navigateToSleepTimer = {},
        navigateToCamera = {},
        navigateToLiveListen = {},
        navigateToLiveTranslation = {},
        navigateToHeartRateScreen = {},
        navigateToDebugScreen = {},
        navigateToOverlaySettings = {},
        navigateToProxConnectSettings = {}
    )
}
