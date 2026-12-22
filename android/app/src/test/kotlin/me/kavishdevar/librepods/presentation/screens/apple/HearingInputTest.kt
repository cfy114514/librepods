package me.kavishdevar.librepods.presentation.screens.apple

import org.junit.Assert.*
import org.junit.Test

class HearingInputTest {
    @Test fun acceptsDecimalSeparatorsAndBounds() {
        assertEquals(0f, parseLoss("0"))
        assertEquals(12.5f, parseLoss("12.5"))
        assertEquals(12.5f, parseLoss(" 12,5 "))
        assertEquals(100f, parseLoss("100.00"))
    }

    @Test fun partialAndUnsupportedValuesCannotBeSubmitted() {
        for (text in listOf("", " ", "-1", "101", "14.", "1e2", "NaN", "Infinity", "0x4", "1f")) {
            assertNull(text, parseLoss(text))
        }
    }
}
