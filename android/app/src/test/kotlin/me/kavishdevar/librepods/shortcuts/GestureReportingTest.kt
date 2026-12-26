package me.kavishdevar.librepods.shortcuts

import me.kavishdevar.librepods.core.data.RawGestures
import me.kavishdevar.librepods.core.data.StemAction
import me.kavishdevar.librepods.core.data.StemPressType
import me.kavishdevar.librepods.core.devices.AirPodsModel
import me.kavishdevar.librepods.core.devices.AppleSettings
import me.kavishdevar.librepods.core.devices.CameraGesture
import me.kavishdevar.librepods.data.RepeatedPresses
import me.kavishdevar.librepods.data.StemShortcutPress
import me.kavishdevar.librepods.data.StemShortcutSide.LEFT
import me.kavishdevar.librepods.data.StemShortcutSide.RIGHT
import me.kavishdevar.librepods.data.effectiveStemSettings
import org.junit.Assert.*
import org.junit.Test

class GestureReportingTest {
    private val model = AirPodsModel.AIRPODS_4_ANC
    private val camera = CameraWindow("com.android.camera", 100)
    private val custom = AppleSettings(
        cameraGesture = CameraGesture.SINGLE_PRESS,
        rightLongPressAction = StemAction.VOLUME_DOWN,
        repeatedPresses = RepeatedPresses(
            leftDouble = StemAction.VOLUME_DOWN,
            rightDouble = StemAction.VOLUME_UP,
            leftTriple = StemAction.DIGITAL_ASSISTANT
        )
    )

    @Test fun captureFlagsFollowTheirOwnSettingsAndCallsReturnControlsToTheDevice() {
        assertEquals(15.toByte(), custom.requestedGestures(model, true, camera, false)?.mask)
        assertEquals(14.toByte(), custom.requestedGestures(model, true, null, false)?.mask)
        assertEquals(1.toByte(), custom.requestedGestures(model, false, camera, false)?.mask)
        assertEquals(0.toByte(), custom.requestedGestures(model, false, null, false)?.mask)
        assertEquals(RawGestures(), custom.requestedGestures(model, true, camera, true))
        assertEquals(RawGestures(), custom.requestedGestures(AirPodsModel.UNKNOWN, true, camera, false))
        assertNull(custom.requestedGestures(AirPodsModel.AIRPODS_MAX_2, true, camera, false))
        assertEquals(RawGestures(), AppleSettings().requestedGestures(model, true, camera, false))
    }

    @Test fun everyPressKeepsItsBudAndCannotFallThroughToAnotherAction() {
        val dispatch = custom.effectiveStemSettings(model)
        assertNull(dispatch.forwardedAction(LEFT, StemPressType.SINGLE_PRESS))
        assertEquals(StemAction.VOLUME_DOWN, dispatch.forwardedAction(LEFT, StemPressType.DOUBLE_PRESS))
        assertEquals(StemAction.VOLUME_UP, dispatch.forwardedAction(RIGHT, StemPressType.DOUBLE_PRESS))
        assertEquals(StemAction.PREVIOUS_TRACK, dispatch.forwardedAction(RIGHT, StemPressType.TRIPLE_PRESS))
        assertEquals(StemAction.CYCLE_listening_mode_MODES, dispatch.forwardedAction(LEFT, StemPressType.LONG_PRESS))
        assertEquals(StemAction.VOLUME_DOWN, dispatch.forwardedAction(RIGHT, StemPressType.LONG_PRESS))
        val assistant = requireNotNull(dispatch.shortcutBinding(LEFT, StemPressType.TRIPLE_PRESS))
        assertEquals(LEFT, assistant.side)
        assertEquals(StemShortcutPress.TRIPLE_PRESS, assistant.press)
        assertEquals(StemAction.DIGITAL_ASSISTANT, assistant.action)
        assertNull(assistant.target)
        assertNull(dispatch.shortcutBinding(RIGHT, StemPressType.TRIPLE_PRESS))
        assertNull(dispatch.shortcutBinding(LEFT, StemPressType.DOUBLE_PRESS))
    }

    @Test fun changingTheAssignmentInvalidatesOnlyTheRelevantShortcut() {
        val original = custom.shortcutBinding(LEFT, StemPressType.TRIPLE_PRESS)
        val other = custom.copy(rightLongPressAction = StemAction.NEXT_TRACK)
        assertEquals(original, other.shortcutBinding(LEFT, StemPressType.TRIPLE_PRESS))
        val reset = custom.copy(repeatedPresses = RepeatedPresses())
        assertNull(reset.shortcutBinding(LEFT, StemPressType.TRIPLE_PRESS))
        assertNull(reset.forwardedAction(RIGHT, StemPressType.TRIPLE_PRESS))
        assertEquals(8.toByte(), reset.requestedGestures(model, true, null, false)?.mask)
        val moved = reset.copy(leftLongPressAction = StemAction.DIGITAL_ASSISTANT)
        assertNotEquals(original, moved.shortcutBinding(LEFT, StemPressType.LONG_PRESS))
    }

    @Test fun cameraDoesNotClaimDoubleOrTripleAndNativeReportsRemainIgnored() {
        val native = AppleSettings(cameraGesture = CameraGesture.LONG_PRESS)
        assertEquals(RawGestures(long = true), native.requestedGestures(model, true, camera, false))
        for (press in StemPressType.entries) {
            assertNull(native.forwardedAction(LEFT, press))
            assertNull(native.forwardedAction(RIGHT, press))
        }
        val double = native.copy(repeatedPresses = RepeatedPresses(leftDouble = StemAction.PLAY_PAUSE))
        assertEquals(2.toByte(), double.requestedGestures(model, true, null, false)?.mask)
        assertEquals(10.toByte(), double.requestedGestures(model, true, camera, false)?.mask)
        assertEquals(RawGestures(), double.requestedGestures(model, true, camera, true))
    }
}
