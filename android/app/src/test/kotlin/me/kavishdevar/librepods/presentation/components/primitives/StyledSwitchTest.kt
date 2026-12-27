package me.kavishdevar.librepods.presentation.components.primitives

import android.app.Application
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.LayoutDirection
import me.kavishdevar.librepods.data.app.AccessibilitySettings
import me.kavishdevar.librepods.data.app.Design
import me.kavishdevar.librepods.data.app.DesignSystem
import me.kavishdevar.librepods.presentation.ComposeScreenTest
import me.kavishdevar.librepods.presentation.design.LibrePodsTheme
import me.kavishdevar.librepods.presentation.design.LocalGlassEffects
import me.kavishdevar.librepods.presentation.drawWindowRegion
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [33, 37], qualifiers = "w360dp-h600dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class StyledSwitchTest : ComposeScreenTest() {
    @Test fun reducedTransparencyCanDrawTheStateAndItsSymbolsOnASoftwareCanvas() {
        var value by mutableStateOf(false)
        var rtl by mutableStateOf(false)
        val changes = mutableListOf<Boolean>()
        renderRaw {
            LibrePodsTheme(
                design = Design(system = DesignSystem.Apple),
                accessibilitySettings = AccessibilitySettings(reduceTransparency = true, differentiateWithoutColor = true)
            ) {
                assertFalse(LocalGlassEffects.current)
                CompositionLocalProvider(LocalLayoutDirection provides
                    (if (rtl) LayoutDirection.Rtl else LayoutDirection.Ltr)) {
                    StyledSwitch(value, { value = it; changes.add(it) },
                        backgroundColor = MaterialTheme.colorScheme.surface)
                }
            }
        }
        val toggle = compose.onNode(isToggleable())
        for (reverse in listOf(false, true)) {
            compose.runOnIdle { rtl = reverse }
            toggle.assertIsOff()
            val before = compose.onRoot().drawWindowRegion()
            toggle.performClick().assertIsOn()
            val after = compose.onRoot().drawWindowRegion()
            try {
                assertFalse(before.sameAs(after))
            } finally {
                before.recycle()
                after.recycle()
            }
            toggle.performClick().assertIsOff()
        }
        assertEquals(listOf(true, false, true, false), changes)
    }
}
