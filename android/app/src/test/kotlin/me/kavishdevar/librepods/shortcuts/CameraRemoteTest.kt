package me.kavishdevar.librepods.shortcuts

import me.kavishdevar.librepods.core.data.StemAction
import me.kavishdevar.librepods.core.data.StemPressType
import me.kavishdevar.librepods.core.devices.AirPodsModel
import me.kavishdevar.librepods.core.devices.AppleSettings
import me.kavishdevar.librepods.core.devices.CameraGesture
import org.junit.Assert.*
import org.junit.Test

class CameraRemoteTest {
    private val camera = CameraWindow("com.android.camera", 200)
    private val single = AppleSettings(cameraGesture = CameraGesture.SINGLE_PRESS)
    private val hold = AppleSettings(cameraGesture = CameraGesture.LONG_PRESS)

    @Test fun separateCyclesRequestLongPressEventsOnlyWithPermission() {
        val custom = single.copy(leftListeningMask = 6)
        assertEquals(RawGestures(false, true), custom.reporting(true, null))
        assertEquals(RawGestures(false, false), custom.reporting(false, null))
        assertEquals(RawGestures(true, true), custom.reporting(true, custom.cameraPress(camera)))
        assertEquals(RawGestures(false, false), custom.copy(leftListeningMask = null).reporting(true, null))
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
