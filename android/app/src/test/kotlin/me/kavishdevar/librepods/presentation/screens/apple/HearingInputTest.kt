package me.kavishdevar.librepods.presentation.screens.apple

import org.junit.Assert.*
import org.junit.Test
import me.kavishdevar.librepods.data.HearingChannel
import me.kavishdevar.librepods.data.HearingSettings

class HearingInputTest {
    @Test fun acceptsDecimalSeparatorsAndBounds() {
        assertEquals(0f, parseLoss("0"))
        assertEquals(12.5f, parseLoss("12.5"))
        assertEquals(12.5f, parseLoss(" 12,5 "))
        assertEquals(100f, parseLoss("100.00"))
    }

    @Test fun partialAndUnsupportedValuesCannotBeSubmitted() {
        for (text in listOf("", " ", "-1", "101", "14.", "1e2", "NaN", "Infinity", "0x4", "1f",
            "100.0000001", "100,000000000001", "0." + "0".repeat(60) + "1", "9".repeat(1024))) {
            assertNull(text, parseLoss(text))
        }
    }

    private val profile = HearingSettings(
        HearingChannel(floatArrayOf(-10f, -0f, 10f, 20f, 30f, 40f, 50f, 90f), 0.5f, 0f, false, 0.8f),
        HearingChannel(FloatArray(8) { 110f }, -0.9f, 0.1f, true, 0.15f),
        ownVoiceAmplification = 0.66f
    )

    @Test fun editingAnImportedAudiogramOnlyChangesTheChosenField() {
        for (index in 0..15) {
            val inputs = HearingInputs(profile)
            assertSame(profile, inputs.candidate())
            inputs.fields[index] = "50,5"
            val edited = requireNotNull(inputs.candidate())
            val expected = profile.left.eq + profile.right.eq
            expected[index] = 50.5f
            assertTrue(expected.contentEquals(edited.left.eq + edited.right.eq))
            assertEquals(profile, edited.copy(
                left = edited.left.copy(eq = profile.left.eq), right = edited.right.copy(eq = profile.right.eq)
            ))
            inputs.fields[index] = "110.5"
            assertNull(inputs.candidate())
            inputs.discard()
            assertSame(profile, inputs.candidate())
        }
    }

    @Test fun equivalentValuesKeepTheSignOfZeroAndDoNotEnableSaving() {
        val inputs = HearingInputs(profile)
        inputs.fields[1] = "0.0"
        inputs.fields[2] = "10,00"
        assertEquals(profile, inputs.candidate())
        inputs.fields[3] = "99.25"
        val edited = requireNotNull(inputs.candidate())
        assertEquals((-0f).toRawBits(), edited.left.eq[1].toRawBits())
    }

    @Test fun sharedEditsStartWithEachEarsOwnValues() {
        assertEquals(HearingTarget.Left, HearingTarget.initial(profile, custom = false))
        val symmetric = profile.copy(right = profile.left)
        assertEquals(HearingTarget.Both, HearingTarget.initial(symmetric, custom = false))
        assertEquals(HearingTarget.Left, HearingTarget.initial(symmetric, custom = true))
        for (side in HearingTarget.entries) {
            val edited = side.edit(profile) { it.copy(tone = -0.7f) }
            assertEquals(if (side == HearingTarget.Right) profile.left else profile.left.copy(tone = -0.7f), edited.left)
            assertEquals(if (side == HearingTarget.Left) profile.right else profile.right.copy(tone = -0.7f), edited.right)
        }
    }
}
