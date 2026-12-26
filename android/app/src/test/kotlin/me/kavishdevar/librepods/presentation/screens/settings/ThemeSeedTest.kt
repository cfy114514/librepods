package me.kavishdevar.librepods.presentation.screens.settings

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import me.kavishdevar.librepods.presentation.screens.settings.appearance.ThemeSeed
import me.kavishdevar.librepods.presentation.screens.settings.appearance.seedHex
import org.junit.Assert.*
import org.junit.Test
import kotlin.random.Random

class ThemeSeedTest {
    @Test fun acceptsOnlySixHexDigitsWithAnOptionalLeadingHash() {
        assertEquals(Color.Black, ThemeSeed.parse(" 000000 "))
        assertEquals(Color.White, ThemeSeed.parse("#ffffff"))
        assertEquals(Color(0xff00ab09), ThemeSeed.parse("  #00Ab09"))
        for (text in listOf("", "###123", "#123", "#12abcd7", "0xF91122", "12345Z", "-12345", "１２３４５６")) {
            assertNull(text, ThemeSeed.parse(text))
        }
    }

    @Test fun roundTripsSeedColorsIncludingLeadingZerosWithoutChangingTheAlpha() {
        val random = Random(613)
        repeat(16_384) {
            val argb = random.nextInt() or 0xff000000.toInt()
            val text = Color(argb).seedHex()
            assertEquals(7, text.length)
            assertTrue(text.startsWith('#'))
            assertEquals(argb, ThemeSeed.parse(text)!!.toArgb())
        }
    }
}
