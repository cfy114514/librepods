package me.kavishdevar.librepods.shortcuts

import android.app.LocaleManager
import android.content.ComponentName
import android.content.pm.PackageManager
import android.content.pm.ShortcutManager
import android.content.res.Configuration
import androidx.test.platform.app.InstrumentationRegistry
import me.kavishdevar.librepods.R
import me.kavishdevar.librepods.presentation.activities.MainActivity
import org.junit.Assert.*
import org.junit.Test

class ListeningShortcutRegistrationTest {
    @Test fun launcherResolvesAPrivateModeShortcutForTheInstalledVariant() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val manager = context.getSystemService(ShortcutManager::class.java)
        val shortcut = manager.manifestShortcuts.single { it.id == LISTENING_SHORTCUT_ID }
        assertEquals(context.packageName, shortcut.`package`)
        assertEquals(ComponentName(context, MainActivity::class.java), shortcut.activity)
        // Static shortcuts can be resolved by the system before an app locale override.
        val system = context.createConfigurationContext(Configuration().apply {
            setLocales(context.getSystemService(LocaleManager::class.java).systemLocales)
        })
        val labels = listOf(context, system).map { it.getString(R.string.listening_shortcut_short) }
        assertTrue(shortcut.isEnabled)
        val intent = checkNotNull(shortcut.intent)
        assertEquals(LISTENING_SHORTCUT_ACTION, intent.action)
        val entry = ComponentName(context, ListeningShortcutActivity::class.java)
        assertEquals(entry, intent.component)
        val info = context.packageManager.getActivityInfo(entry, PackageManager.ComponentInfoFlags.of(0))
        assertTrue(info.enabled)
        assertFalse(info.exported)
        assertTrue(info.taskAffinity.isNullOrEmpty())
        assertTrue("Unexpected launcher label ${shortcut.shortLabel}, expected $labels", shortcut.shortLabel.toString() in labels)
    }
}
