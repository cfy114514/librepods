package me.kavishdevar.librepods.shortcuts

import me.kavishdevar.librepods.core.devices.LidReport
import me.kavishdevar.librepods.data.mediaHold
import me.kavishdevar.librepods.data.hasActiveCall
import me.kavishdevar.librepods.core.devices.AppleState
import me.kavishdevar.librepods.core.bluetooth.aacp.types.AudioSourceType
import me.kavishdevar.librepods.core.data.apple.AccessoryState
import me.kavishdevar.librepods.core.data.StemAction
import me.kavishdevar.librepods.core.data.RawGestures
import me.kavishdevar.librepods.core.data.StemPressType
import me.kavishdevar.librepods.core.devices.AirPodsModel
import me.kavishdevar.librepods.core.devices.AppleSettings
import me.kavishdevar.librepods.core.devices.CameraGesture
import me.kavishdevar.librepods.data.StemShortcutSide
import me.kavishdevar.librepods.data.effectiveStemSettings
import me.kavishdevar.librepods.data.sideMask
import me.kavishdevar.librepods.database.Converters
import org.junit.Assert.*
import org.junit.Test

class CameraRemoteTest {
    private val camera = CameraWindow("com.android.camera", 200)
    private val single = AppleSettings(cameraGesture = CameraGesture.SINGLE_PRESS)
    private val hold = AppleSettings(cameraGesture = CameraGesture.LONG_PRESS)

    @Test fun mediaControlDoesNotStealTheOtherBudsListeningModeOrNativePress() {
        val saved = AppleSettings(rightLongPressAction = StemAction.PLAY_PAUSE)
        val ready = saved.effectiveStemSettings(AirPodsModel.AIRPODS_PRO_3)
        assertEquals(StemAction.PLAY_PAUSE, ready.mediaHold(StemShortcutSide.RIGHT))
        assertNull(ready.mediaHold(StemShortcutSide.LEFT))
        assertEquals(RawGestures(false, true), ready.reporting(true, null))
        assertEquals(RawGestures(false, false), ready.reporting(false, null))
        val unknown = saved.effectiveStemSettings(AirPodsModel.UNKNOWN)
        assertNull(unknown.mediaHold(StemShortcutSide.RIGHT))
        assertEquals(RawGestures(false, false), unknown.reporting(true, null))
        assertEquals(StemAction.PLAY_PAUSE, saved.rightLongPressAction)
    }

    @Test fun anotherHostsCallBlocksMediaControlsEvenIfThePhoneIsIdle() {
        val idle = AppleState()
        assertFalse(idle.hasActiveCall())
        for (state in listOf(AccessoryState.Call, AccessoryState.HangingUp, AccessoryState.Ringing)) {
            val report = idle.copy(state = state, lidReport = LidReport(false, 0, false, false))
            assertTrue(report.hasActiveCall())
            assertFalse(report.copy(lidReport = null).hasActiveCall())
        }
        assertTrue(idle.copy(audioSource = idle.audioSource.copy(type = AudioSourceType.CALL)).hasActiveCall())
    }

    @Test fun headsetAssistantIsOptInForOneEarAndOnlyForIdentifiedHardware() {
        val chosen = AppleSettings(
            leftLongPressAction = StemAction.DIGITAL_ASSISTANT,
            rightLongPressAction = StemAction.HEADSET_ASSISTANT
        )
        val saved = Converters.bytesToAppleSettings(Converters.appleSettingsToBytes(chosen))
        assertEquals(chosen, saved)
        assertNull(saved.mediaHold(StemShortcutSide.LEFT))
        assertEquals(StemAction.HEADSET_ASSISTANT, saved.mediaHold(StemShortcutSide.RIGHT))
        assertEquals(StemAction.HEADSET_ASSISTANT, StemAction.fromString("HEADSET_ASSISTANT"))
        for (model in listOf(AirPodsModel.AIRPODS_MAX_USBC, AirPodsModel.UNKNOWN)) {
            assertNull(saved.effectiveStemSettings(model).mediaHold(StemShortcutSide.RIGHT))
        }
        assertFalse(saved.reporting(paid = false, camera = null).long)
    }

    @Test fun separateCyclesRequestLongPressEventsOnlyWithPermission() {
        val custom = single.copy(leftListeningMask = 6)
        assertEquals(RawGestures(false, true), custom.reporting(true, null))
        assertEquals(RawGestures(false, false), custom.reporting(false, null))
        assertEquals(RawGestures(true, true), custom.reporting(true, custom.cameraPress(camera)))
        assertEquals(RawGestures(false, false), custom.copy(leftListeningMask = null).reporting(true, null))
    }

    @Test fun unidentifiedPairKeepsNativeHoldsUntilItsModelIsKnown() {
        val saved = single.copy(leftListeningMask = 0x0c, rightListeningMask = 0x06)
        val unknown = saved.effectiveStemSettings(AirPodsModel.UNKNOWN)
        val modes = listOf(3, 4, 2)
        assertEquals(RawGestures(false, false), unknown.reporting(true, null))
        assertNull(unknown.sideMask(StemShortcutSide.LEFT, modes))
        assertNull(unknown.sideMask(StemShortcutSide.RIGHT, modes))
        val known = saved.effectiveStemSettings(AirPodsModel.AIRPODS_PRO_3)
        assertEquals(0x0c, known.sideMask(StemShortcutSide.LEFT, modes))
        assertEquals(0x06, known.sideMask(StemShortcutSide.RIGHT, modes))
        assertEquals(RawGestures(false, true), known.reporting(true, null))
        assertFalse(known.reporting(false, null).long)
        assertFalse(saved.effectiveStemSettings(AirPodsModel.AIRPODS_MAX_USBC).reporting(true, null).long)
        val assistant = saved.copy(rightLongPressAction = StemAction.DIGITAL_ASSISTANT)
            .effectiveStemSettings(AirPodsModel.UNKNOWN)
        assertTrue(assistant.reporting(true, null).long)
        assertNull(assistant.sideMask(StemShortcutSide.LEFT, modes))
    }

    @Test fun onlyExplicitGesturesOnExactCameraPackagesAreEligible() {
        assertFalse(AirPodsModel.UNKNOWN.supportsCameraRemote())
        assertNull(AppleSettings().cameraPress(camera))
        assertNull(single.cameraPress(null))
        assertNull(single.cameraPress(CameraWindow("not.a.camera", 0)))
        assertNull(single.cameraPress(CameraWindow("com.android.camera.tools", 0)))
        assertEquals(StemPressType.LONG_PRESS, hold.cameraPress(camera))
        val custom = single.copy(cameraPackage = "net.sourceforge.opencamera")
        assertTrue(custom.matchesCamera(camera.packageName))
        assertTrue(custom.matchesCamera("net.sourceforge.opencamera"))
        assertFalse(single.matchesCamera("net.sourceforge.opencamera"))
        assertFalse(validCameraPackage("a.b "))
        assertFalse(validCameraPackage("net..camera"))
        assertFalse(validCameraPackage("a." + "c".repeat(256)))
    }

    @Test fun leavingCameraPreservesASeparateLongPressAssignmentAndEntitlements() {
        val settings = single.copy(rightLongPressAction = StemAction.DIGITAL_ASSISTANT)
        assertEquals(RawGestures(true, true), settings.reporting(true, settings.cameraPress(camera)))
        assertEquals(RawGestures(true, false), settings.reporting(false, settings.cameraPress(camera)))
        assertEquals(RawGestures(false, true), settings.reporting(true, settings.cameraPress(null)))
        assertEquals(RawGestures(false, false), settings.reporting(false, settings.cameraPress(null)))
        assertEquals(RawGestures(false, true), hold.reporting(false, hold.cameraPress(camera)))
        assertEquals(RawGestures(false, false), hold.reporting(true, null))
    }

    @Test fun staleFutureOrPreCameraPressNeverLaunchesACommand() {
        val shutter = CameraShutter({ 1_000 }) { error("unexpected key") }
        assertNull(shutter.capture(camera, 199) { true })
        assertNull(shutter.capture(camera, 249) { true })
        assertNull(shutter.capture(camera, 1_001) { true })
        assertNull(shutter.capture(camera, 1_000) { false })
    }

    @Test fun switchingAppsOrReopeningTheSamePackageInvalidatesPermissionWait() {
        var foreground: CameraWindow? = camera
        val shutter = CameraShutter({ 300 }) { allowed ->
            assertTrue(allowed())
            foreground = CameraWindow(camera.packageName, 301)
            assertFalse(allowed())
            false
        }
        assertNull(shutter.capture(camera, 300) { foreground === camera })
    }

    @Test fun duplicatePressCantOpenAnotherCommandAndTimeoutReleasesGuard() {
        var now = 300L
        var calls = 0
        lateinit var shutter: CameraShutter
        shutter = CameraShutter({ now }) { allowed ->
            calls++
            assertNull(shutter.capture(camera, now) { true })
            if (calls == 1) now += 4_001
            allowed()
        }
        assertNull(shutter.capture(camera, now) { true })
        assertEquals(true, shutter.capture(camera, now) { true })
        assertEquals(2, calls)
    }

    @Test fun deniedRootOnlyShowsFailureForACurrentRequest() {
        var active = true
        val denied = CameraShutter({ 300 }) { throw java.io.IOException() }
        assertEquals(false, denied.capture(camera, 300) { active })
        active = false
        assertNull(denied.capture(camera, 300) { active })
    }
}
