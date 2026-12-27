package me.kavishdevar.librepods.core.bluetooth.att

import kotlin.math.abs
import me.kavishdevar.librepods.data.HearingChannel
import me.kavishdevar.librepods.data.HearingSettings
import me.kavishdevar.librepods.data.withLevels
import org.junit.Assert.*
import org.junit.Test

class HearingLevelTest {
    private fun levels(left: Float, right: Float) = HearingSettings(
        HearingChannel(FloatArray(8) { -5f }, left, 0.2f, false, 0.3f),
        HearingChannel(FloatArray(8) { 65f }, right, -0.5f, true, 0.9f)
    )

    @Test fun sharedGainPreservesTheDifferenceEvenWhenOneEarReachesItsLimit() {
        val profile = levels(-0.5f, 0.8f)
        val top = profile.withLevels(gain = 1f)
        assertEquals(-0.3f, top.left.amplification, 1e-6f)
        assertEquals(1f, top.right.amplification, 0f)
        val bottom = top.withLevels(gain = -1f)
        assertEquals(-1f, bottom.left.amplification, 0f)
        assertEquals(0.3f, bottom.right.amplification, 1e-6f)
        val restored = bottom.withLevels(gain = profile.netAmplification)
        assertEquals(-0.5f, restored.left.amplification, 1e-6f)
        assertEquals(0.8f, restored.right.amplification, 1e-6f)
    }

    @Test fun signedZeroAndImpossibleGesturesDoNotCreateAChange() {
        val original = levels(-0f, 0f)
        assertEquals(original, levels(0f, -0f))
        assertEquals(original.hashCode(), levels(0f, -0f).hashCode())
        assertSame(original, original.withLevels(gain = Float.NaN))
        assertSame(original, original.withLevels(pan = Float.NEGATIVE_INFINITY))
    }

    @Test fun sharedGainCannotAlterOppositeExtremes() {
        for (value in listOf(-1f, 1f)) {
            val profile = levels(value, -value)
            assertEquals(profile, profile.withLevels(gain = 0.3f))
            assertEquals(profile, profile.withLevels(gain = -0.3f))
            assertEquals(levels(0f, 0f), profile.withLevels(pan = 0f))
        }
    }

    @Test fun preserveEveryStartingPairWhenSweepingGainAndOnlyChangeBalanceOnRequest() {
        for (left in -20..20) for (right in -20..20) {
            val original = levels(left / 20f, right / 20f)
            assertSame(original, original.withLevels())
            val separation = original.right.amplification - original.left.amplification
            val room = 1f - abs(separation) / 2f
            var draft = original
            for (step in -20..20) {
                val requested = step / 20f
                draft = draft.withLevels(gain = requested)
                assertTrue(draft.left.amplification in -1f..1f)
                assertTrue(draft.right.amplification in -1f..1f)
                assertEquals(separation, draft.right.amplification - draft.left.amplification, 2e-6f)
                assertEquals(requested.coerceIn(-room, room), draft.netAmplification, 2e-6f)
                assertEquals(original.left.copy(amplification = draft.left.amplification), draft.left)
                assertEquals(original.right.copy(amplification = draft.right.amplification), draft.right)
                val balanced = draft.withLevels(pan = requested * 2f)
                assertEquals(requested * 2f, balanced.right.amplification - balanced.left.amplification, 1e-6f)
            }
        }
    }
}
