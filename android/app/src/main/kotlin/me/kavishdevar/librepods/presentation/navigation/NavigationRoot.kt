package me.kavishdevar.librepods.presentation.navigation

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.navigation3.runtime.NavBackStack
import androidx.savedstate.SavedState
import androidx.savedstate.serialization.decodeFromSavedState
import androidx.savedstate.serialization.encodeToSavedState
import me.kavishdevar.librepods.core.bluetooth.MacAddress
import me.kavishdevar.librepods.core.devices.AppleDevice
import me.kavishdevar.librepods.core.devices.ConnectionState
import me.kavishdevar.librepods.core.devices.Device

internal val screenBackStackSaver = Saver<NavBackStack<Screen>, SavedState>(
    save = { encodeToSavedState(it) },
    restore = { saved ->
        try {
            decodeFromSavedState<NavBackStack<Screen>>(saved)
        } catch (_: IllegalArgumentException) {
            // Older LongPress entries stored a localized label in place of the side enum.
            // Return to the normal entry screen instead of guessing which ear to edit.
            null
        }
    }
)

@Composable
fun rememberScreenNavBackStack(vararg elements: Screen): NavBackStack<Screen> {
    return rememberSaveable(saver = screenBackStackSaver) {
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
