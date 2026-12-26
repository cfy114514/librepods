package me.kavishdevar.librepods.presentation.navigation

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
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
            decodeFromSavedState<NavBackStack<Screen>>(saved).takeIf { it.isNotEmpty() }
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

internal data class ConnectedAccessory(val device: AppleDevice, val session: Long) {
    val address get() = device.macAddress

    fun currentIn(devices: Map<MacAddress, Device<*, *, *>>) =
        devices[address] === device && device.connectionState.value == ConnectionState.CONNECTED &&
            device.aacp.sessionId == session
}

@Composable
internal fun connectedAccessories(devices: Map<MacAddress, Device<*, *, *>>): List<ConnectedAccessory> {
    val connected = mutableListOf<ConnectedAccessory>()
    for (device in devices.values) {
        if (device !is AppleDevice) continue
        key(device) {
            val status by device.connectionState.collectAsState()
            if (status == ConnectionState.CONNECTED) {
                // A rapid reconnect can conflate intermediate state emissions.
                val number by device.connectionNumber.collectAsState()
                connected.add(key(number) { ConnectedAccessory(device, device.aacp.sessionId) })
            }
        }
    }
    return connected
}

@Composable
internal fun rememberDeviceNavigation(
    showOnboarding: Boolean,
    ready: Boolean,
    devicesState: State<Map<MacAddress, Device<*, *, *>>>,
    connected: List<ConnectedAccessory>
): NavBackStack<Screen> {
    // Permission changes must discard a private detail stack, including after recreation.
    val stack = key(showOnboarding) {
        rememberScreenNavBackStack(if (showOnboarding) Screen.Onboarding else Screen.DeviceList)
    }
    var seenSessions by rememberSaveable { mutableStateOf(longArrayOf()) }
    LaunchedEffect(showOnboarding, ready, connected) {
        if (showOnboarding || !ready) return@LaunchedEffect
        val peer = connected.singleOrNull()
        if (peer != null && peer.session !in seenSessions && stack.singleOrNull() == Screen.DeviceList &&
            peer.currentIn(devicesState.value)) {
            stack.add(Screen.AppleScreen(peer.address))
        }
        // Back, rotation or a second accessory disconnecting must not undo a manual choice.
        seenSessions = connected.map { it.session }.toLongArray()
    }
    return stack
}

@Composable
fun NavigationRoot(
    showReleaseNotes: Boolean = false,
    updatesShown: () -> Unit = {},
    showOnboarding: Boolean = false,
    onboardingComplete: () -> Unit = {},
    devicesReady: Boolean,
    devicesState: State<Map<MacAddress, Device<*, *, *>>>
) {
    val connected = connectedAccessories(devicesState.value)
    val backStack = rememberDeviceNavigation(showOnboarding, devicesReady, devicesState, connected)
    AppNavGraph(
        backStack = backStack,
        devicesState = devicesState,
        devicesReady = devicesReady,
        connected = connected,
        showReleaseNotes = showReleaseNotes,
        updatesShown = updatesShown,
        onboardingComplete = onboardingComplete
    )
}
