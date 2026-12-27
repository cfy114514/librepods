package me.kavishdevar.librepods.presentation.navigation

import android.app.Application
import androidx.navigation3.runtime.NavBackStack
import androidx.navigation3.runtime.NavKey
import androidx.savedstate.serialization.encodeToSavedState
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import me.kavishdevar.librepods.core.bluetooth.MacAddress
import me.kavishdevar.librepods.data.CallAction
import me.kavishdevar.librepods.data.StemShortcutSide
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@Serializable
private sealed interface LegacyScreen : NavKey {
    @Serializable
    @SerialName("me.kavishdevar.librepods.presentation.navigation.Screen.CallControl")
    data class Call(val macAddress: MacAddress, val action: String) : LegacyScreen

    @Serializable
    @SerialName("me.kavishdevar.librepods.presentation.navigation.Screen.LongPress")
    data class LongPress(val macAddress: MacAddress, val bud: String) : LegacyScreen
}

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [33, 37])
class NavigationRestoreTest {
    private val address = MacAddress("01:23:45:67:89:AB")

    @Test fun savedRecordingsRemainInSettingsWithoutStoringADeviceOrAFile() {
        val stack = NavBackStack<Screen>(Screen.DeviceList, Screen.AppSettings, Screen.SavedRecordings)
        val restored = requireNotNull(screenBackStackSaver.restore(encodeToSavedState(stack)))
        assertEquals(stack.toList(), restored.toList())
        assertEquals(Screen.AppSettings, restored.selectedSection())
        restored.leaveDevice(address)
        assertEquals(Screen.SavedRecordings, restored.last())
    }

    @Test fun anEmptyRestoredStackFallsBackBeforeBuildingTheNavigationScene() {
        assertNull(screenBackStackSaver.restore(encodeToSavedState(NavBackStack<Screen>())))
    }

    @Test fun restoredDetailsWithoutADeviceListCannotBecomeTheRoot() {
        val orphan = NavBackStack<Screen>(Screen.AppleScreen(address), Screen.Accessibility(address))
        assertNull(screenBackStackSaver.restore(encodeToSavedState(orphan)))
    }

    @Test fun legacySideLabelsFallBackToTheEntryScreenWithoutGuessingASide() {
        for (label in listOf("Left", "左", "Right", "右")) {
            val legacy = NavBackStack<LegacyScreen>(LegacyScreen.LongPress(address, label))
            assertNull(screenBackStackSaver.restore(encodeToSavedState(legacy)))
        }
    }

    @Test fun currentBackStackRestoresBothTheSelectedDeviceAndSide() {
        for (side in StemShortcutSide.entries) {
            val stack = NavBackStack<Screen>(Screen.DeviceList, Screen.AppleScreen(address), Screen.LongPress(address, side))
            assertEquals(stack.toList(), screenBackStackSaver.restore(encodeToSavedState(stack))?.toList())
        }
    }

    @Test fun localizedCallLabelsCannotTurnMuteIntoHangUpAfterALanguageChange() {
        for (label in listOf("Mute/Unmute", "Hang Up", "静音与取消静音", "结束通话")) {
            val legacy = NavBackStack<LegacyScreen>(LegacyScreen.Call(address, label))
            assertNull(screenBackStackSaver.restore(encodeToSavedState(legacy)))
        }
        for (action in CallAction.entries) {
            val stack = NavBackStack<Screen>(Screen.DeviceList, Screen.CallControl(address, action))
            assertEquals(stack.toList(), screenBackStackSaver.restore(encodeToSavedState(stack))?.toList())
        }
    }

    @Test fun disconnectOnlyUnwindsRoutesFromTheMatchingDevice() {
        val other = MacAddress("AB:CD:EF:12:34:56")
        val stack = NavBackStack<Screen>(
            Screen.DeviceList, Screen.AppleScreen(other), Screen.AppleScreen(address),
            Screen.Accessibility(address), Screen.HearingProtection(address)
        )
        stack.leaveDevice(other)
        assertEquals(5, stack.size)
        stack.leaveDevice(address)
        assertEquals(listOf(Screen.DeviceList, Screen.AppleScreen(other)), stack.toList())
        stack.leaveDevice(address)
        assertEquals(Screen.AppleScreen(other), stack.last())
        stack.leaveDevice(other)
        assertEquals(Screen.DeviceList, stack.single())
    }
}
