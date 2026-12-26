package me.kavishdevar.librepods.presentation

import android.content.res.Configuration
import androidx.test.platform.app.InstrumentationRegistry
import me.kavishdevar.librepods.R
import me.kavishdevar.librepods.presentation.components.appLanguages
import me.kavishdevar.librepods.presentation.components.nativeName
import org.junit.Assert.*
import org.junit.Test

class AppLanguagesDeviceTest {
    @Test fun installedLanguageMenuIsCompleteAndLocalized() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val languages = context.appLanguages()
        val titles = languages.associate { locale ->
            val config = Configuration(context.resources.configuration).apply { setLocale(locale) }
            locale.toLanguageTag() to context.createConfigurationContext(config).getString(R.string.app_language)
        }
        assertEquals(setOf("en", "de", "es", "fr", "hi", "it", "ja", "ko", "pt", "ru", "tr", "uk", "vi", "zh-CN", "zh-TW"), titles.keys)
        assertEquals(languages.size, languages.map { it.nativeName() }.distinct().size)
        assertEquals("应用语言", titles["zh-CN"])
        assertEquals("應用程式語言", titles["zh-TW"])
        assertEquals("App language", titles["en"])
        assertEquals("ऐप की भाषा", titles["hi"])
        assertEquals("Язык приложения", titles["ru"])
        assertEquals("Lingua dell’app", titles["it"])
        assertFalse(titles.filterKeys { it != "en" }.values.any { it.isBlank() || it == titles["en"] })
    }
}
