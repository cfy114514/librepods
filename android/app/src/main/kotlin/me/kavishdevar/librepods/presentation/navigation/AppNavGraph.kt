package me.kavishdevar.librepods.presentation.navigation

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.navigation3.runtime.NavBackStack
import kotlinx.coroutines.flow.first
import me.kavishdevar.librepods.LibrePodsApplication
import me.kavishdevar.librepods.core.bluetooth.MacAddress
import me.kavishdevar.librepods.core.devices.AppleDevice
import me.kavishdevar.librepods.core.devices.ConnectionState
import me.kavishdevar.librepods.core.devices.Device
import me.kavishdevar.librepods.presentation.screens.apple.RecordingExportDialog
import me.kavishdevar.librepods.presentation.screens.canFindNearby
import me.kavishdevar.librepods.presentation.viewmodel.AppleViewModel
import me.kavishdevar.librepods.shortcuts.supportsCameraRemote

@Composable
internal fun AppNavGraph(
    backStack: NavBackStack<Screen>,
    devicesState: State<Map<MacAddress, Device<*, *, *>>>,
    devicesReady: Boolean,
    connected: List<ConnectedAccessory>,
    showReleaseNotes: Boolean = false,
    updatesShown: () -> Unit = {},
) {
    val devices by devicesState
    val application = LocalContext.current.applicationContext as LibrePodsApplication
    val appDataRepository = application.appDataRepository
    val models = rememberDeviceModelScope(devices, devicesReady)
    val createModel = remember(application) {
        { device: AppleDevice ->
            AppleViewModel(device, appDataRepository, application.recordingRepository, application.heartRateRepository)
        }
    }

    ObserveDeviceRoute(backStack, devices, devicesReady)
    // A disconnect can remove the recorder route while Android's picker is open.
    // Own the result above both the device stack and the narrow/wide layouts.
    RecordingExportDialog()

    val appSettings by appDataRepository.settings.collectAsState()

    AdaptiveDeviceLayout(backStack, devicesState, connected) { splitPane ->
        ScreenNavDisplay(backStack, appSettings.swipeAnywhereForBack) { screen, navigateBack ->
            RenderScreenContent(
                screen = screen,
                splitPane = splitPane,
                backStack = backStack,
                navigateBack = navigateBack,
                devices = devices,
                appDataRepository = appDataRepository,
                models = models,
                createModel = createModel,
                showReleaseNotes = showReleaseNotes,
                updatesShown = updatesShown
            )
        }
    }
}

@Composable
internal fun ObserveDeviceRoute(
    stack: NavBackStack<Screen>,
    devices: Map<MacAddress, Device<*, *, *>>,
    ready: Boolean
) {
    // Live Listen, translation and settings can stay open independently of the
    // accessory they were launched from. Keep watching the detail page below.
    val route = stack.lastOrNull { it is DeviceScreen } as? DeviceScreen ?: return
    var wasConnected by rememberSaveable(route.macAddress.value) { mutableStateOf(false) }
    val device = devices[route.macAddress] as? AppleDevice
    if (device == null) {
        // A restored screen may precede the service or its asynchronous database read.
        LaunchedEffect(route, ready) {
            if (ready) stack.leaveDevice(route.macAddress)
        }
        return
    }
    if (route is Screen.FindNearby) {
        // Losing the audio link is a reason to keep looking. Losing the pairing isn't.
        LaunchedEffect(route, device, ready) {
            if (ready) {
                device.state.first { !it.canFindNearby }
                if (stack.lastOrNull() == route) stack.leaveDevice(route.macAddress)
            }
        }
        return
    }
    if (route is Screen.CameraControl && !device.metadata.collectAsState().value.model.supportsCameraRemote()) {
        LaunchedEffect(route) {
            if (stack.size > 1 && stack.last() == route) stack.removeAt(stack.lastIndex)
        }
    }
    LaunchedEffect(device, ready) {
        device.connectionState.collect { state ->
            when (state) {
                ConnectionState.CONNECTED -> wasConnected = true
                ConnectionState.DISCONNECTED, ConnectionState.AVAILABLE -> {
                    if (wasConnected && ready) stack.leaveDevice(device.macAddress)
                }
                else -> Unit
            }
        }
    }
}

/** Only unwind the nearest device. Keep any independent pages above it. */
internal fun NavBackStack<Screen>.leaveDevice(address: MacAddress) {
    var index = indexOfLast { it is DeviceScreen }
    while (index > 0 && (get(index) as? DeviceScreen)?.macAddress == address) {
        removeAt(index--)
    }
}
