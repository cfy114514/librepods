package me.kavishdevar.librepods.data

import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.cbor.Cbor
import me.kavishdevar.librepods.core.bluetooth.aacp.packet.StemPressPacket
import me.kavishdevar.librepods.core.data.RawGestures
import me.kavishdevar.librepods.core.data.StemAction
import me.kavishdevar.librepods.core.data.StemPressBud
import me.kavishdevar.librepods.core.data.StemPressType
import me.kavishdevar.librepods.core.devices.AirPodsModel
import me.kavishdevar.librepods.core.devices.AppleSettings
import me.kavishdevar.librepods.data.StemShortcutSide.LEFT
import me.kavishdevar.librepods.data.StemShortcutSide.RIGHT
import org.junit.Assert.*
import org.junit.Test

class RepeatedPressesTest {
    private val double = StemPressType.DOUBLE_PRESS
    private val triple = StemPressType.TRIPLE_PRESS
    private val model = AirPodsModel.AIRPODS_4_ANC

    @Test fun eachRawGestureFlagAndBothBudsHaveDistinctWireValues() {
        for (mask in 0..15) {
            val gestures = RawGestures(
                single = mask and 1 != 0, double = mask and 2 != 0,
                triple = mask and 4 != 0, long = mask and 8 != 0
            )
            assertEquals(mask.toByte(), gestures.mask)
        }
        for (side in StemPressBud.entries) {
            for (press in StemPressType.entries) {
                val packet = StemPressPacket.parse(ByteArray(6) + press.value + side.value)
                assertEquals(side, packet.stemPressBud)
                assertEquals(press, packet.stemPressType)
            }
        }
    }

    @Test fun oneSideOverridesOnlyOneTypeAndRestoringDefaultsReturnsItToFirmware() {
        val defaults = RepeatedPresses()
        val custom = defaults.assigned(LEFT, double, StemAction.VOLUME_DOWN)
        assertEquals(StemAction.VOLUME_DOWN, custom.forwardedAction(LEFT, double))
        assertEquals(StemAction.NEXT_TRACK, custom.forwardedAction(RIGHT, double))
        for (side in StemShortcutSide.entries) {
            assertNull(custom.forwardedAction(side, triple))
            assertNull(custom.forwardedAction(side, StemPressType.SINGLE_PRESS))
            assertNull(custom.forwardedAction(side, StemPressType.LONG_PRESS))
        }
        assertEquals(defaults, custom.assigned(LEFT, double, StemAction.NEXT_TRACK))
        assertFalse(defaults.customDouble)
        assertFalse(defaults.customTriple)
    }

    @OptIn(ExperimentalSerializationApi::class)
    @Test fun allFourAssignmentsRoundTripAndRetainTheirOriginalSideAndPress() {
        val old = Cbor.decodeFromByteArray(AppleSettings.serializer(), byteArrayOf(0xa0.toByte()))
        assertEquals(RepeatedPresses(), old.repeatedPresses)
        val options = model.repeatedPressChoices()
        assertEquals(7, options.size)
        for (a in options) for (b in options) for (c in options) for (d in options) {
            val chosen = RepeatedPresses()
                .assigned(LEFT, double, a).assigned(RIGHT, double, b)
                .assigned(LEFT, triple, c).assigned(RIGHT, triple, d)
            val data = Cbor.encodeToByteArray(AppleSettings.serializer(), old.copy(repeatedPresses = chosen))
            val saved = Cbor.decodeFromByteArray(AppleSettings.serializer(), data)
            val actual = saved.effectiveStemSettings(model).repeatedPresses
            assertEquals(a, actual.action(LEFT, double))
            assertEquals(b, actual.action(RIGHT, double))
            assertEquals(c, actual.action(LEFT, triple))
            assertEquals(d, actual.action(RIGHT, triple))
            assertEquals(a != StemAction.NEXT_TRACK || b != StemAction.NEXT_TRACK, actual.customDouble)
            assertEquals(c != StemAction.PREVIOUS_TRACK || d != StemAction.PREVIOUS_TRACK, actual.customTriple)
            assertEquals(old.leftLongPressAction, saved.leftLongPressAction)
            assertEquals(old.rightLongPressAction, saved.rightLongPressAction)
        }
    }

    @Test fun incompleteIdentificationCannotStealGesturesOrErasePreferences() {
        val custom = RepeatedPresses(leftDouble = StemAction.VOLUME_DOWN, rightTriple = StemAction.DIGITAL_ASSISTANT)
        val saved = AppleSettings(repeatedPresses = custom)
        for (other in listOf(AirPodsModel.UNKNOWN, AirPodsModel.AIRPODS_4, AirPodsModel.AIRPODS_MAX_2)) {
            assertTrue(other.repeatedPressChoices().isEmpty())
            assertEquals(RepeatedPresses(), saved.effectiveStemSettings(other).repeatedPresses)
        }
        assertEquals(custom, saved.effectiveStemSettings(model).repeatedPresses)
    }

    @Test fun aMalformedPreferenceCannotTriggerAnAppOrAnUnrelatedGesture() {
        for (unsafe in listOf(StemAction.HEADSET_ASSISTANT, StemAction.CUSTOM_SHORTCUT)) {
            val stored = RepeatedPresses(leftDouble = unsafe, leftTriple = StemAction.NEXT_TRACK)
            val safe = stored.supportedBy(model)
            assertNull(safe.forwardedAction(LEFT, double))
            assertEquals(StemAction.NEXT_TRACK, safe.forwardedAction(LEFT, triple))
            assertEquals(safe, safe.assigned(RIGHT, double, unsafe))
            assertEquals(safe, safe.assigned(RIGHT, StemPressType.SINGLE_PRESS, StemAction.VOLUME_UP))
        }
    }
}
