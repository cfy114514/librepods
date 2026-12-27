package me.kavishdevar.librepods.presentation.navigation

import android.app.Application
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.navigation3.runtime.NavBackStack
import me.kavishdevar.librepods.core.bluetooth.MacAddress
import me.kavishdevar.librepods.core.bluetooth.aacp.types.MagicKeyType
import me.kavishdevar.librepods.core.devices.AirPodsModel
import me.kavishdevar.librepods.core.devices.AppleState
import me.kavishdevar.librepods.core.devices.ConnectionState
import me.kavishdevar.librepods.core.devices.Device
import me.kavishdevar.librepods.presentation.AccessoryScreenTest
import me.kavishdevar.librepods.presentation.screens.apple.ControlsTestRunner
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(ControlsTestRunner::class)
@Config(application = Application::class, sdk = [33, 37])
class DeviceNavigationTest : AccessoryScreenTest() {
    private val devices = mutableStateOf<Map<MacAddress, Device<*, *, *>>>(emptyMap())
    private val ready = mutableStateOf(true)
    private val onboarding = mutableStateOf(false)
    private val visible = mutableStateOf(true)
    private var currentStack: NavBackStack<Screen>? = null
    private val stack get() = checkNotNull(currentStack)
    private lateinit var draft: MutableState<String>
    private lateinit var peers: List<ConnectedAccessory>

    private fun show() {
        renderRaw {
            val holder = rememberSaveableStateHolder()
            if (visible.value) holder.SaveableStateProvider("activity") {
                DeviceNavigation(
                    onboarding.value, ready.value, devices,
                    setup = { currentStack = null }
                ) { active, connected ->
                    currentStack = active
                    peers = connected
                    draft = rememberSaveable { mutableStateOf("") }
                    ObserveDeviceRoute(active, devices.value, ready.value)
                }
            }
        }
    }

    private fun update(action: () -> Unit) {
        compose.runOnIdle(action)
        compose.waitForIdle()
    }

    @Test fun finishingOnboardingOrLoadingOpensTheSoleActiveAccessoryOnlyOnce() {
        val first = device("Home")
        devices.value = mapOf(first.macAddress to first)
        ready.value = false
        onboarding.value = true
        show()
        assertNull(currentStack)
        update { onboarding.value = false }
        assertEquals(Screen.DeviceList, stack.single())
        update { ready.value = true }
        assertEquals(Screen.AppleScreen(first.macAddress), stack.last())
        update { stack.removeAt(stack.lastIndex) }
        update { visible.value = false }
        update { visible.value = true }
        assertEquals(Screen.DeviceList, stack.single())
        update { ready.value = false }
        update { ready.value = true }
        assertEquals(Screen.DeviceList, stack.single())
    }

    @Test fun revokingAccessWhileTheActivityIsGoneDiscardsItsSavedPrivateStack() {
        val first = device("Home")
        ready.value = false
        show()
        update {
            stack.add(Screen.AppleScreen(first.macAddress))
            stack.add(Screen.Accessibility(first.macAddress))
            draft.value = "Home"
        }
        update { visible.value = false }
        update { visible.value = true }
        assertEquals("Home", draft.value)
        assertEquals(Screen.Accessibility(first.macAddress), stack.last())
        update { visible.value = false }
        update { onboarding.value = true }
        update { visible.value = true }
        assertNull(currentStack)

        update { onboarding.value = false }
        assertEquals(listOf(Screen.DeviceList), stack.toList())
        assertEquals("", draft.value)
    }

    @Test fun manualDeviceChoiceSurvivesTheOtherAccessoryLeaving() {
        val first = device("Home")
        val second = device("Studio")
        devices.value = listOf(first, second).associateBy { it.macAddress }
        show()
        assertEquals(Screen.DeviceList, stack.single())
        assertEquals(2, peers.size)
        update { devices.value = mapOf(first.macAddress to first) }
        assertEquals(Screen.DeviceList, stack.single())
        update { stack.add(Screen.AppleScreen(first.macAddress)) }
        update { stack.add(Screen.Accessibility(first.macAddress)) }
        update { devices.value = emptyMap() }
        assertEquals(Screen.DeviceList, stack.single())
    }

    @Test fun finderStaysThroughAudioLossAndRestorationButEndsWhenTheDeviceIsForgotten() {
        val saved = AppleState(magicKeys = mapOf(MagicKeyType.ENC_KEY to ByteArray(16)))
        val pair = device("Home", state = saved)
        devices.value = mapOf(pair.macAddress to pair)
        show()
        val finder = Screen.FindNearby(pair.macAddress)
        update {
            stack.removeAt(stack.lastIndex)
            stack.add(finder)
        }
        assertEquals(Screen.DeviceList, stack.selectedSection())
        update { pair.adapterOff() }
        assertEquals(ConnectionState.DISCONNECTED, pair.connectionState.value)
        assertEquals(finder, stack.last())
        update { visible.value = false }
        update { visible.value = true }
        assertEquals(finder, stack.last())
        update { pair.loadInitialState(AppleState(), pair.settings.value, pair.metadata.value) }
        assertEquals(Screen.DeviceList, stack.single())
        update {
            pair.loadInitialState(saved, pair.settings.value, pair.metadata.value)
            stack.add(finder)
        }
        assertEquals(finder, stack.last())
        update { devices.value = emptyMap() }
        assertEquals(Screen.DeviceList, stack.single())
    }

    @Test fun mediaEqRestoresTheChosenDeviceAndLeavesWithItsConnection() {
        val pair = device("Home")
        devices.value = mapOf(pair.macAddress to pair)
        show()
        val equalizer = Screen.MediaEqualizer(pair.macAddress)
        update { stack.add(equalizer) }
        update { visible.value = false }
        update { visible.value = true }
        assertEquals(equalizer, stack.last())
        update { pair.adapterOff() }
        assertEquals(Screen.DeviceList, stack.single())
    }

    @Test fun restoreWaitsForServiceAndRejectsAStaleCameraRoute() {
        val first = device("Studio", AirPodsModel.AIRPODS_MAX_USBC)
        ready.value = false
        show()
        update {
            stack.add(Screen.AppleScreen(first.macAddress))
            stack.add(Screen.CameraControl(first.macAddress))
        }
        assertEquals(Screen.CameraControl(first.macAddress), stack.last())
        update { visible.value = false }
        update { visible.value = true }
        assertEquals(Screen.CameraControl(first.macAddress), stack.last())
        update {
            devices.value = mapOf(first.macAddress to first)
            ready.value = true
        }
        assertEquals(Screen.AppleScreen(first.macAddress), stack.last())
        update { onboarding.value = true }
        assertNull(currentStack)
        update { onboarding.value = false }
        assertEquals(Screen.DeviceList, stack.single())
    }

    @Test fun disconnectBehindLiveListenKeepsTheToolAndSkipsTheOldDetailsOnBack() {
        val pair = device("Studio")
        devices.value = mapOf(pair.macAddress to pair)
        show()
        val details = Screen.AppleScreen(pair.macAddress)
        val listen = Screen.LiveListen(pair.macAddress)
        assertEquals(details, stack.last())
        update { stack.navigateFrom(details, listen) }
        update { pair.linkLost() }
        assertEquals(listOf(Screen.DeviceList, listen), stack.toList())
        update { stack.removeAt(stack.lastIndex) }
        assertEquals(Screen.DeviceList, stack.single())
    }

    @Test fun losingPairingUnderTranslationDoesNotReopenTheRemovedPeerAfterPairingAgain() {
        val first = device("Studio")
        devices.value = mapOf(first.macAddress to first)
        show()
        val translation = Screen.LiveTranslation(first.macAddress)
        update { stack.navigateFrom(Screen.AppleScreen(first.macAddress), translation) }
        update { devices.value = emptyMap() }
        assertEquals(listOf(Screen.DeviceList, translation), stack.toList())
        val replacement = device("New", slot = 0)
        update { devices.value = mapOf(replacement.macAddress to replacement) }
        update { stack.removeAt(stack.lastIndex) }
        assertEquals(Screen.DeviceList, stack.single())
        assertTrue(peers.single().currentIn(devices.value))
    }

    @Test fun settingsAndItsChildrenKeepTheirHistoryWhenAnUnderlyingDeviceDisconnects() {
        val pair = device("Studio")
        devices.value = mapOf(pair.macAddress to pair)
        show()
        update {
            stack.add(Screen.OverlaySettings(pair.macAddress))
            stack.add(Screen.AppSettings)
            stack.add(Screen.AppAppearance)
        }
        update { pair.adapterOff() }
        assertEquals(listOf(Screen.DeviceList, Screen.AppSettings, Screen.AppAppearance), stack.toList())
        assertEquals(Screen.AppSettings, stack.selectedSection())
    }

    @Test fun restoringAToolAfterDisconnectWaitsForServiceThenSkipsTheOldDetails() {
        val pair = device("Studio")
        devices.value = mapOf(pair.macAddress to pair)
        show()
        val details = Screen.AppleScreen(pair.macAddress)
        val translation = Screen.LiveTranslation(pair.macAddress)
        update { stack.navigateFrom(details, translation) }
        update { visible.value = false }
        update {
            ready.value = false
            devices.value = emptyMap()
            pair.linkLost()
            visible.value = true
        }
        assertEquals(listOf(Screen.DeviceList, details, translation), stack.toList())
        update { devices.value = mapOf(pair.macAddress to pair) }
        assertEquals(listOf(Screen.DeviceList, details, translation), stack.toList())
        update { ready.value = true }
        assertEquals(listOf(Screen.DeviceList, translation), stack.toList())
    }

    @Test fun aNewConnectionDuringSettingsNeverStealsFocusOrReusesAStaleRow() {
        val old = device("Old")
        val current = device("New", slot = 0)
        show()
        update { stack.add(Screen.AppSettings) }
        update { devices.value = mapOf(old.macAddress to old) }
        assertEquals(Screen.AppSettings, stack.last())
        val previous = peers.single()
        assertTrue(previous.currentIn(devices.value))
        update { devices.value = mapOf(current.macAddress to current) }
        assertFalse(previous.currentIn(devices.value))
        assertTrue(peers.single().currentIn(devices.value))
        update { stack.removeAt(stack.lastIndex) }
        assertEquals(Screen.DeviceList, stack.single())
    }
}
