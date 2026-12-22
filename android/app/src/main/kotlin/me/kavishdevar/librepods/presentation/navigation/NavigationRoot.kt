package me.kavishdevar.librepods.presentation.navigation

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.saveable.rememberSerializable
import androidx.navigation3.runtime.NavBackStack
import kotlinx.serialization.serializer
import me.kavishdevar.librepods.core.bluetooth.MacAddress
import me.kavishdevar.librepods.core.devices.AppleDevice
import me.kavishdevar.librepods.core.devices.ConnectionState
import me.kavishdevar.librepods.core.devices.Device

@Composable
fun rememberScreenNavBackStack(vararg elements: Screen): NavBackStack<Screen> {
    return rememberSerializable(serializer = serializer()) {
        NavBackStack(*elements)
    }
}

@Composable
fun NavigationRoot(
    showReleaseNotes: Boolean = false,
    updatesShown: () -> Unit = {},
    showOnboarding: Boolean = false,
    onboardingComplete: () -> Unit = {},
    devicesState: State<Map<MacAddress, Device<*, *, *>>>
) {
    val devices by devicesState

    val backStack = rememberScreenNavBackStack(if (showOnboarding) Screen.Onboarding else Screen.DeviceList)

    // Permission changes can also happen while the activity is stopped or being restored.
    LaunchedEffect(showOnboarding) {
        if (showOnboarding != (backStack.firstOrNull() == Screen.Onboarding)) {
            backStack.clear()
            backStack.add(if (showOnboarding) Screen.Onboarding else Screen.DeviceList)
        }
    }

    val connectedDevice = devices.values.filter {
        it.connectionState.collectAsState().value == ConnectionState.CONNECTED
    }.singleOrNull()

    LaunchedEffect(connectedDevice) {
        if (connectedDevice != null && !showOnboarding && !showReleaseNotes &&
            backStack.singleOrNull() == Screen.DeviceList) {
            when (connectedDevice) {
                is AppleDevice -> backStack.add(Screen.AppleScreen(connectedDevice.macAddress))
            }
        }
    }

    AppNavGraph(
        backStack = backStack,
        devicesState = devicesState,
        showReleaseNotes = showReleaseNotes,
        updatesShown = updatesShown,
        onboardingComplete = onboardingComplete,
    )
}
