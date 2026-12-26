package me.kavishdevar.librepods.presentation.navigation

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalContext
import androidx.navigation3.runtime.NavBackStack
import me.kavishdevar.librepods.LibrePodsApplication
import me.kavishdevar.librepods.core.bluetooth.MacAddress
import me.kavishdevar.librepods.core.devices.AppleDevice
import me.kavishdevar.librepods.core.devices.ConnectionState
import me.kavishdevar.librepods.core.devices.Device

@Composable
fun AppNavGraph(
    backStack: NavBackStack<Screen>,
    devicesState: State<Map<MacAddress, Device<*, *, *>>>,
    showReleaseNotes: Boolean = false,
    updatesShown: () -> Unit = {},
    onboardingComplete: () -> Unit = {},
) {
    val devices by devicesState
    val context = LocalContext.current

    val appDataRepository by lazy { (context.applicationContext as LibrePodsApplication).appDataRepository }
    val recordingRepository by lazy { (context.applicationContext as LibrePodsApplication).recordingRepository }
    val heartRateRepository by lazy { (context.applicationContext as LibrePodsApplication).heartRateRepository }

    val currentDevice: Device<*, *, *>? = devices[backStack.lastOrNull()?.let { (it as? DeviceScreen)?.macAddress }]

    LaunchedEffect(currentDevice) {
        val device = currentDevice as? AppleDevice ?: return@LaunchedEffect

        var wasConnected = false

        device.connectionState.collect { state ->
            when (state) {
                ConnectionState.CONNECTED -> {
                    wasConnected = true
                }

                ConnectionState.DISCONNECTED -> {
                    if (!wasConnected) return@collect

                    backStack.leaveDevice(device.macAddress)
                }

                else -> Unit
            }
        }
    }

    val appSettings by appDataRepository.settings.collectAsState()

    ScreenNavDisplay(backStack, appSettings.swipeAnywhereForBack) { screen, navigateBack ->
        RenderScreenContent(
            screen = screen,
            backStack = backStack,
            navigateBack = navigateBack,
            devices = devices,
            appDataRepository = appDataRepository,
            recordingRepository = recordingRepository,
            heartRateRepository = heartRateRepository,
            showReleaseNotes = showReleaseNotes,
            updatesShown = updatesShown,
            onboardingComplete = onboardingComplete
        )
    }
}

/** Drop one disconnected device's detail stack without queuing callbacks against future pages. */
internal fun NavBackStack<Screen>.leaveDevice(address: MacAddress) {
    while (size > 1 && (last() as? DeviceScreen)?.macAddress == address) {
        removeAt(lastIndex)
    }
}
