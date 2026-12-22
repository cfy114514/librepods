package me.kavishdevar.librepods.presentation.screens.live

import me.kavishdevar.librepods.translation.TranslationPair
import org.junit.Assert.*
import org.junit.Test
import java.util.Locale

class TranslationLanguagesTest {
    private val english = TranslationPair("en", "zh-CN")
    private val german = TranslationPair("de", "zh-CN")
    private val french = TranslationPair("de", "fr")

    @Test fun filtersDuplicatesAndUsesOnlyInstalledDirections() {
        val choices = TranslationLanguages(
            listOf(german, english, english, TranslationPair("en", "EN"), TranslationPair("en", "")), Locale.CHINA
        )
        assertEquals(2, choices.pairs.size)
        assertEquals(english, choices.choose(null, null))
        assertNull(choices.reversed(english))
        assertNull(TranslationLanguages(emptyList(), Locale.CHINA).choose("en", "zh-CN"))
    }

    @Test fun keepsTheChosenPairThenPrefersTheSameSourceOnRefresh() {
        val reverse = TranslationPair("zh-CN", "en")
        val choices = TranslationLanguages(listOf(german, french, english, reverse), Locale.CHINA)
        assertEquals(reverse, choices.reversed(english))
        assertEquals(french, choices.choose("de", "fr"))
        assertEquals(german, choices.choose("de", "en"))
        assertEquals(english, choices.choose("en", "fr"))
    }
}
