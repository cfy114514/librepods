package me.kavishdevar.librepods.core.devices

import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.cbor.Cbor
import me.kavishdevar.librepods.core.bluetooth.aacp.types.CustomEq
import org.junit.Assert.*
import org.junit.Test

@OptIn(ExperimentalSerializationApi::class)
class SavedEqualizerTest {
    @Test fun existingSettingsStartEmptyAndAllBandPositionsRoundTripPerDevice() {
        val codec = AppleSettings.serializer()
        val old = Cbor.decodeFromByteArray(codec, byteArrayOf(0xa0.toByte()))
        assertNull(old.savedEq)
        val other = old.copy(rightListeningMask = 6, keepHeartRateHistory = true)
        for (i in 0..100) {
            val curve = CustomEq(2, i, 100 - i, i * 47 % 101)
            val chosen = other.updateSavedEq(null, curve)
            val saved = Cbor.decodeFromByteArray(codec, Cbor.encodeToByteArray(codec, chosen))
            assertEquals(curve, saved.savedEq)
            assertEquals(other, saved.updateSavedEq(curve, null))
            assertNull(other.savedEq)
        }
    }

    @Test fun staleConfirmationsCannotReplaceANewerCurveOrOtherSettings() {
        val first = CustomEq(2, 30, 70, 90)
        val next = first.copy(high = 23)
        val old = AppleSettings(savedEq = first)
        val fresh = old.updateSavedEq(first, next).copy(earDetectionEnabled = false)
        assertSame(fresh, fresh.updateSavedEq(first, null))
        assertSame(fresh, fresh.updateSavedEq(first, first))
        assertSame(fresh, fresh.updateSavedEq(next, first.copy(state = 1)))
        assertEquals(fresh.copy(savedEq = first), fresh.updateSavedEq(next, first))
    }
}
