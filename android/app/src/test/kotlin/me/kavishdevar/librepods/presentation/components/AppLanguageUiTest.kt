package me.kavishdevar.librepods.presentation.components

import android.app.Application
import android.app.LocaleConfig
import android.app.LocaleManager
import android.os.LocaleList
import androidx.compose.ui.test.*
import me.kavishdevar.librepods.R
import me.kavishdevar.librepods.data.app.DesignSystem
import me.kavishdevar.librepods.presentation.ComposeScreenTest
import me.kavishdevar.librepods.presentation.assertReadableText
import me.kavishdevar.librepods.presentation.saveSnapshot
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import java.util.Locale

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [33, 37])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class AppLanguageUiTest : ComposeScreenTest() {
    private val chinese = Locale.SIMPLIFIED_CHINESE
    private val traditional = Locale.TRADITIONAL_CHINESE

    @Test fun aliasesKeepScriptsDistinctAndUnknownLanguagesDoNotMeanSystemDefault() {
        val options = listOf(Locale.ENGLISH, chinese, traditional)
        assertEquals(null, options.matchingLanguage(null))
        assertEquals(Locale.ENGLISH, options.matchingLanguage(Locale.US))
        assertEquals(chinese, options.matchingLanguage(Locale.forLanguageTag("zh-Hans-SG")))
        assertEquals(traditional, options.matchingLanguage(Locale.forLanguageTag("zh-Hant-HK")))
        assertEquals(Locale.ITALY, options.matchingLanguage(Locale.ITALY))
        assertNotEquals(chinese.nativeName(), traditional.nativeName())
    }

    // Robolectric's PackageParser omits the generated localeConfig manifest resource.
    // The packaged XML is checked separately by verify_apk.py and the device test.
    @Implements(LocaleConfig::class)
    class LanguageConfig {
        @Implementation fun getSupportedLocales(): LocaleList =
            LocaleList.forLanguageTags("en,de,es,fr,hi,it,ja,ko,pt,ru,tr,uk,vi,zh-CN,zh-TW")
    }

    @Test @Config(qualifiers = "zh-rCN-w360dp-h780dp-xhdpi", shadows = [LanguageConfig::class])
    fun languagePickerAndAndroidSettingRoundTrip() {
        render { AppLanguagePreference(welcome = true) }
        val activity = host.get()
        val supported = activity.appLanguages()
        assertTrue("Missing language configuration: $supported", supported.containsAll(
            listOf(chinese, traditional, Locale.KOREAN, Locale.ENGLISH, Locale.ITALIAN,
                Locale.forLanguageTag("hi"), Locale.forLanguageTag("ru"))
        ))
        val android = activity.getSystemService(LocaleManager::class.java)
        val previous = android.applicationLocales
        try {
            android.applicationLocales = LocaleList.getEmptyLocaleList()
            row(R.string.app_language).performClick()
            row(R.string.app_language_system).assertIsSelected()
            compose.onNode(isDialog()).saveSnapshot("languages-list")
            compose.onNode(hasScrollToIndexAction()).performScrollToKey(traditional.toLanguageTag())
            compose.onNodeWithText(traditional.nativeName()).assertIsDisplayed().performClick()
            assertEquals(LocaleList(traditional), android.applicationLocales)
            row(R.string.app_language).performClick()
            compose.onNodeWithContentDescription(activity.getString(R.string.scene_close)).performClick()
            assertEquals(LocaleList(traditional), android.applicationLocales)
            row(R.string.app_language).performClick()
            row(R.string.app_language_system).performClick()
            assertTrue(android.applicationLocales.isEmpty)
        } finally {
            android.applicationLocales = previous
        }
    }

    @Implements(LocaleConfig::class)
    class NoLanguageConfig {
        @Implementation fun getSupportedLocales(): LocaleList? = null
    }

    @Test @Config(shadows = [NoLanguageConfig::class])
    fun missingConfigTakesTheUserToSystemSettings() {
        render { AppLanguagePreference(welcome = true) }
        row(R.string.app_language).performClick()
        val intent = org.robolectric.Shadows.shadowOf(host.get()).nextStartedActivity
        assertEquals(android.provider.Settings.ACTION_APP_LOCALE_SETTINGS, intent.action)
        assertEquals("package:${host.get().packageName}", intent.dataString)
    }

    @Test @Config(qualifiers = "w390dp-h844dp-night-xhdpi")
    fun appleSettingsShowTheSystemDefaultWithoutPairing() {
        render(DesignSystem.Apple) { AppLanguagePreference() }
        row(R.string.app_language_system).assertIsDisplayed()
        row(R.string.app_language).assertHasClickAction().assertIsDisplayed()
        snapshot("languages-apple")
    }

    @Test @Config(qualifiers = "es-w568dp-h280dp-land-night-xhdpi", fontScale = 2f)
    fun shortLandscapeWithLongTitleAllowsSelectingTheFinalLanguage() {
        var chosen: Locale? = null
        render {
            AppLanguageDialog(
                listOf(Locale.ENGLISH, Locale.FRENCH, Locale.KOREAN, chinese, traditional),
                traditional, { fail("Unexpected dismissal") }
            ) { chosen = it }
        }
        compose.onNode(hasScrollToIndexAction()).performScrollToKey(traditional.toLanguageTag())
        val option = compose.onNodeWithText(traditional.nativeName()).assertIsSelected().assertIsDisplayed()
        compose.onNode(isDialog()).saveSnapshot("languages-compact")
        option.assertReadableText()
        option.performClick()
        assertEquals(traditional, chosen)
    }
}
