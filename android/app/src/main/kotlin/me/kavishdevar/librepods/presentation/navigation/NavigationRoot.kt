package me.kavishdevar.librepods.presentation.navigation

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.navigation3.runtime.NavBackStack
import androidx.savedstate.SavedState
import androidx.savedstate.serialization.decodeFromSavedState
import androidx.savedstate.serialization.encodeToSavedState
import me.kavishdevar.librepods.core.bluetooth.MacAddress
import me.kavishdevar.librepods.core.devices.AppleDevice
import me.kavishdevar.librepods.core.devices.ConnectionState
import me.kavishdevar.librepods.core.devices.Device
import me.kavishdevar.librepods.presentation.screens.onboarding.OnboardingScreen

internal val screenBackStackSaver = Saver<NavBackStack<Screen>, SavedState>(
    save = { encodeToSavedState(it) },
    restore = { saved ->
        try {
            decodeFromSavedState<NavBackStack<Screen>>(saved).takeIf { it.firstOrNull() == Screen.DeviceList }
        } catch (_: IllegalArgumentException) {
            // Older long press and call pages stored localized labels. Never guess
            // which ear or call action a legacy back stack was editing.
            null
        }
    }
)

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

/**
 * A stopped activity can be restored with different permissions. Consume its saved
 * subtree before showing setup, so a later grant cannot revive a private editor.
 */
@Composable
internal fun DeviceNavigation(
    showOnboarding: Boolean,
    ready: Boolean,
    devicesState: State<Map<MacAddress, Device<*, *, *>>>,
    setup: @Composable () -> Unit,
    content: @Composable (NavBackStack<Screen>, List<ConnectedAccessory>) -> Unit
) {
    val pages = rememberSaveableStateHolder()
    var seenSessions by rememberSaveable { mutableStateOf(longArrayOf()) }
    pages.SaveableStateProvider(showOnboarding) {
        if (showOnboarding) {
            setup()
        } else {
            val connected = connectedAccessories(devicesState.value)
            val stack = rememberSaveable(saver = screenBackStackSaver) {
                NavBackStack<Screen>(Screen.DeviceList)
            }
            LaunchedEffect(ready, connected) {
                if (!ready) return@LaunchedEffect
                val peer = connected.singleOrNull()
                if (peer != null && peer.session !in seenSessions && stack.singleOrNull() == Screen.DeviceList &&
                    peer.currentIn(devicesState.value)) {
                    stack.add(Screen.AppleScreen(peer.address))
                }
                // Back, rotation or a second accessory disconnecting must not undo a manual choice.
                seenSessions = connected.map { it.session }.toLongArray()
            }
            content(stack, connected)
        }
    }
    SideEffect { pages.removeState(!showOnboarding) }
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
    DeviceNavigation(
        showOnboarding, devicesReady, devicesState,
        setup = { SinglePaneWindow { OnboardingScreen(onboardingComplete) } }
    ) { backStack, connected ->
        AppNavGraph(
            backStack = backStack,
            devicesState = devicesState,
            devicesReady = devicesReady,
            connected = connected,
            showReleaseNotes = showReleaseNotes,
            updatesShown = updatesShown
        )
    }
}
