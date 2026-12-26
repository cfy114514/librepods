package me.kavishdevar.librepods.data

import android.app.Application
import android.content.ComponentName
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.content.pm.ResolveInfo
import me.kavishdevar.librepods.presentation.screens.apple.ControlsTestRunner
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.shadow.api.Shadow
import org.robolectric.shadows.ShadowApplicationPackageManager

@RunWith(ControlsTestRunner::class)
@Config(application = Application::class, sdk = [33, 37], shadows = [AndroidStemShortcutsTest.RecordingPackages::class])
class AndroidStemShortcutsTest {
    @Implements(className = "android.app.ApplicationPackageManager", isInAndroidSdk = false)
    class RecordingPackages : ShadowApplicationPackageManager() {
        val launchers = mutableListOf<ResolveInfo>()
        val resolved = mutableMapOf<String, ResolveInfo>()
        var listings = 0
        var appLookups = 0
        var resolutions = 0
        var systemLookups = 0

        @Implementation
        fun queryIntentActivities(intent: Intent, flags: PackageManager.ResolveInfoFlags): List<ResolveInfo> {
            if (intent.action != Intent.ACTION_MAIN || !intent.hasCategory(Intent.CATEGORY_LAUNCHER)) {
                return super.queryIntentActivities(intent, flags.value.toInt())
            }
            listings++
            return launchers
        }

        @Implementation
        override fun getLaunchIntentForPackage(packageName: String): Intent? {
            appLookups++
            if (packageName !in resolved) return null
            return Intent.makeMainActivity(ComponentName(packageName, "$packageName.Main"))
        }

        @Implementation
        fun resolveActivity(intent: Intent, @Suppress("UNUSED_PARAMETER") flags: PackageManager.ResolveInfoFlags): ResolveInfo? {
            val component = intent.component
            if (component == null) {
                systemLookups++
                return null
            }
            resolutions++
            return resolved[component.packageName]
        }

        fun add(name: String, label: String = name, modify: ActivityInfo.() -> Unit = {}) {
            val app = ApplicationInfo().apply {
                packageName = name
                enabled = true
                nonLocalizedLabel = label
            }
            val match = ResolveInfo().apply {
                activityInfo = ActivityInfo().apply {
                    packageName = name
                    this.name = "$name.Main"
                    applicationInfo = app
                    enabled = true
                    exported = true
                    modify()
                }
            }
            launchers += match
            resolved[name] = match
        }
    }

    private val app = RuntimeEnvironment.getApplication()
    private val packages = Shadow.extract<RecordingPackages>(app.packageManager)
    private val shortcuts = AndroidStemShortcuts(app)

    @Test fun aLargeLauncherCatalogUsesOneQueryRegardlessOfActivityAliases() {
        repeat(480) { id ->
            repeat(2) { packages.add("dev.example.app$id", "Player $id") }
        }
        val options = shortcuts.options()
        assertEquals(480, options.size)
        assertEquals(480, options.map { it.target }.toSet().size)
        val evidence = "listings=${packages.listings} appLookups=${packages.appLookups} " +
            "resolutions=${packages.resolutions} systemLookups=${packages.systemLookups}"
        assertEquals(evidence, 1, packages.listings)
        assertEquals(evidence, SupportedStemShortcut.entries.size, packages.systemLookups)
        assertEquals(evidence, 0, packages.appLookups + packages.resolutions)
    }

    @Test fun launcherFilterHonorsAvailabilityAndAnInvalidAliasDoesNotHideAValidEntry() {
        packages.add("dev.example.disabled") { enabled = false }
        packages.add("dev.example.disabledapp") { applicationInfo.enabled = false }
        packages.add("dev.example.private") { exported = false }
        packages.add("dev.example.suspended") { applicationInfo.flags = ApplicationInfo.FLAG_SUSPENDED }
        packages.add("dev.example.protected") { permission = "dev.example.SPECIAL_PERMISSION" }
        packages.add("dev.example.mislabelled") { applicationInfo.packageName = "dev.example.other" }
        packages.add("dev.example.valid") { exported = false }
        packages.add("dev.example.valid", "Music")
        packages.add("invalid/payload")
        packages.launchers += ResolveInfo()
        val valid = shortcuts.options().single()
        assertEquals("Music", valid.label)
        assertEquals(StemShortcutTarget.App("dev.example.valid"), valid.target)
    }

    @Test fun selectionChecksFreshResolutionIncludingRevokedPermissionsAndReplacementHandlers() {
        val packageName = "dev.example.music"
        packages.add(packageName)
        val target = shortcuts.options().single().target
        assertTrue(shortcuts.isAvailable(target))
        assertEquals(1, packages.appLookups)
        assertEquals(1, packages.resolutions)
        packages.resolved.getValue(packageName).activityInfo.permission = "dev.example.EXTRA_ACCESS"
        assertFalse(shortcuts.isAvailable(target))
        packages.add("dev.example.other")
        packages.resolved[packageName] = packages.resolved.getValue("dev.example.other")
        assertFalse(shortcuts.isAvailable(target))
        packages.resolved.remove(packageName)
        assertFalse(shortcuts.isAvailable(target))
        assertEquals(4, packages.appLookups)
        assertEquals(3, packages.resolutions)
    }

    @Test fun duplicateLabelsUsePackageNamesForStableOrderAndBlankLabelsFallBackToPackage() {
        packages.add("dev.example.zed", "Music")
        packages.add("dev.example.mix", "music")
        packages.add("dev.example.two", "Music\nFake second line")
        packages.add("dev.example.blank", "   ")
        val rows = shortcuts.options()
        assertEquals(listOf("dev.example.blank", "dev.example.mix", "dev.example.two", "dev.example.zed"), rows.map { it.detail })
        assertEquals(listOf("dev.example.blank", "music", "Music", "Music"), rows.map { it.label })
    }
}
