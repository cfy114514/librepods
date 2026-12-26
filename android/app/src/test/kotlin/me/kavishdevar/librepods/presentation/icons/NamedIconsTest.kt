package me.kavishdevar.librepods.presentation.icons

import android.app.Application
import androidx.compose.ui.graphics.vector.ImageVector
import me.kavishdevar.librepods.core.devices.AirPodsModel
import me.kavishdevar.librepods.core.devices.AirPodsSpecs
import me.kavishdevar.librepods.core.devices.DeviceComponent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [33, 37])
class NamedIconsTest {
    private val sets = listOf(AppleIcons, MaterialIcons)

    @Test fun everyDeviceAndBatteryComponentHasArtworkInBothStyles() {
        for (model in AirPodsModel.entries) {
            val spec = AirPodsSpecs.getSpec(model)
            for (icons in sets) {
                assertNotNull("$model accessory", icons.fromName(spec.genericIconName))
                for (part in spec.components) {
                    assertNotNull("$model ${part.type}", icons.fromName(part.iconName))
                    if (part.type == DeviceComponent.CASE) {
                        assertNotNull("$model filled case", icons.fromName(part.iconName + "Fill"))
                    }
                }
            }
        }
    }

    @Test fun unknownNamesDoNotResolveAndValidNamesStaySpecificToTheActiveDesign() {
        for (icons in sets) {
            assertNull(icons.fromName("unknown"))
            assertNull(icons.fromName("settings"))
            assertSame(icons.Settings, icons.fromName("Settings"))
            assertSame(icons.VitalSigns, icons.fromName("VitalSign"))
            assertSame(icons.AirPods1, icons.fromName("AirPods"))
        }
    }

    @Test fun onlyNavigationArrowsMirrorInRtl() {
        for (icons in sets) {
            assertTrue(icons.ArrowBack.autoMirror)
            assertTrue(icons.ChevronRight.autoMirror)
            assertTrue(icons.ChevronLeft.autoMirror)
            assertFalse(icons.AirPodsPro3Left.autoMirror)
            assertFalse(icons.AirPodsPro3Right.autoMirror)
        }
    }

    @Test fun lookupResolvesOnlyTheRequestedVector() {
        var headphones = 0
        var max = 0
        val probe = object : IconSet by MaterialIcons {
            override fun fromName(name: String) = super<IconSet>.fromName(name)
            override val Headphones: ImageVector
                get() {
                    headphones++
                    return MaterialIcons.Headphones
                }
            override val AirPodsMax: ImageVector
                get() {
                    max++
                    return MaterialIcons.AirPodsMax
                }
        }
        repeat(100) { probe.fromName("Headphones") }
        probe.fromName("unknown")
        assertEquals(100, headphones)
        assertEquals(0, max)
    }
}
