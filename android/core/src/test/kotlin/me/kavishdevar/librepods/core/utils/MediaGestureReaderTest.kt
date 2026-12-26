package me.kavishdevar.librepods.core.utils

import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.cbor.Cbor
import me.kavishdevar.librepods.core.data.StemAction
import me.kavishdevar.librepods.core.data.apple.HeadMediaActions
import me.kavishdevar.librepods.core.devices.AppleSettings
import org.junit.Assert.*
import org.junit.Test

class MediaGestureReaderTest {
    private val sample = HeadTracking().run {
        val data = ByteArray(56)
        data[9] = 5
        data[20] = 1
        check(updateFromPayload(data))
        motionReport.value!!
    }
    private fun frame(t: Long, pitch: Float = 0f, yaw: Float = 0f) = sample.copy(
        sensorTimestampUs = (t * 1_000L).toULong(), rotationRate = listOf(yaw, 0f, pitch)
    )

    private fun move(reader: MediaGestureReader, at: Long, nod: Boolean, count: Int = 4): List<StemAction> =
        (0 until count).mapNotNull { i ->
            val t = at + i * 200L
            val v = if (i % 2 == 0) 2f else -2f
            reader.accept(if (nod) frame(t, pitch = v) else frame(t, yaw = v), t)
        }

    @Test fun sustainedMotionCannotRepeatACommandUntilTheHeadRests() {
        for (nod in listOf(true, false)) for (action in HeadMediaActions.choices) {
            val reader = MediaGestureReader(HeadMediaActions(action, action))
            assertEquals(listOf(action), move(reader, 0, nod, count = 500))
            assertEquals(emptyList<StemAction>(), move(reader, 100_000, !nod))
            for (t in 100_800L..101_200L step 200L) assertNull(reader.accept(frame(t), t))
            assertEquals(listOf(action), move(reader, 101_400, !nod))
        }
    }

    @Test fun gapsAndDroppedSamplesNeverCountAsRest() {
        val reader = MediaGestureReader(HeadMediaActions())
        assertEquals(listOf(StemAction.PLAY_PAUSE), move(reader, 0, true))
        assertNull(reader.accept(frame(1000), 1000))
        assertNull(reader.accept(frame(1400), 1400))
        assertTrue(move(reader, 1600, false).isEmpty())
        assertNull(reader.accept(frame(2400), 2400))
        assertNull(reader.accept(frame(3200), 3200))
        assertNull(reader.accept(frame(3500).copy(continuity = 1), 3500))
        assertNull(reader.accept(frame(3800).copy(dropped = true), 3800))
        assertNull(reader.accept(frame(4100), 4100))
        assertTrue(move(reader, 4300, false).isEmpty())
        assertNull(reader.accept(frame(5100), 5100))
        assertNull(reader.accept(frame(5400), 5400))
        assertEquals(listOf(StemAction.NEXT_TRACK), move(reader, 5600, false))
    }

    @Test fun aMainThreadStallDoesNotCompleteAnOldMotion() {
        val reader = MediaGestureReader(HeadMediaActions())
        assertTrue(move(reader, 0, true, 3).isEmpty())
        assertNull(reader.accept(frame(600, pitch = -2f), 2000))
    }

    @OptIn(ExperimentalSerializationApi::class)
    @Test fun onlyFiveMediaActionsAndOffAreAvailableOnEitherAxis() {
        assertEquals(5, HeadMediaActions.choices.distinct().size)
        val old = Cbor.decodeFromByteArray(AppleSettings.serializer(), byteArrayOf(0xa0.toByte()))
        assertEquals(HeadMediaActions(), old.headMediaActions)
        val all = StemAction.entries + null
        for (nod in all) for (shake in all) {
            val actions = HeadMediaActions(nod, shake)
            val chosen = old.copy(headMediaActions = actions)
            val encoded = Cbor.encodeToByteArray(AppleSettings.serializer(), chosen)
            val saved = Cbor.decodeFromByteArray(AppleSettings.serializer(), encoded)
            assertEquals(chosen, saved)
            for (vertical in listOf(true, false)) {
                val expected = when (val a = if (vertical) nod else shake) {
                    StemAction.PLAY_PAUSE, StemAction.NEXT_TRACK, StemAction.PREVIOUS_TRACK,
                    StemAction.VOLUME_DOWN, StemAction.VOLUME_UP -> listOf(a)
                    else -> emptyList()
                }
                assertEquals(expected, move(MediaGestureReader(saved.headMediaActions), 0, vertical))
            }
        }
    }
}
