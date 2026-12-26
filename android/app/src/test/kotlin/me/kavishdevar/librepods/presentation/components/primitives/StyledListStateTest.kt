package me.kavishdevar.librepods.presentation.components.primitives

import android.app.Application
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.height
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.LocalSaveableStateRegistry
import androidx.compose.runtime.saveable.SaveableStateRegistry
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotDisplayed
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.dp
import me.kavishdevar.librepods.data.app.DesignSystem
import me.kavishdevar.librepods.presentation.ComposeScreenTest
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [33, 37], qualifiers = "w360dp-h720dp-xhdpi")
class StyledListStateTest : ComposeScreenTest() {
    private var registry = SaveableStateRegistry(null) { true }

    @Test fun nonScrollingSectionsDoNotContributeScrollOffsetsToSavedActivityState() {
        render {
            CompositionLocalProvider(LocalSaveableStateRegistry provides registry) {
                Column {
                    repeat(64) { section ->
                        StyledList {
                            item { _, _ -> Text("Setting $section") }
                        }
                    }
                }
            }
        }
        compose.runOnIdle {
            assertEquals(0, registry.performSave().values.sumOf { it.size })
        }
    }

    private fun checkRestoration(system: DesignSystem) {
        var shown by mutableStateOf(true)
        var generation by mutableStateOf(1)
        val choices = mutableListOf<Pair<Int, Int>>()
        render(system) {
            if (shown) CompositionLocalProvider(LocalSaveableStateRegistry provides registry) {
                val owner = generation
                StyledList(modifier = Modifier.height(192.dp), scrollEnabled = true) {
                    repeat(15) { index ->
                        styledListItem(contentText = "Choice $index", onClick = { choices += owner to index })
                    }
                }
            }
        }
        val first = compose.onNodeWithText("Choice 0")
        val last = compose.onNodeWithText("Choice 14")
        first.assertIsDisplayed()
        last.assertIsNotDisplayed()
        last.performScrollTo().assertIsDisplayed().performClick()
        val saved = compose.runOnIdle {
            shown = false
            registry.performSave()
        }
        compose.waitForIdle()
        compose.runOnIdle {
            assertTrue(registry.performSave().isEmpty())
            registry = SaveableStateRegistry(saved) { true }
            generation++
            shown = true
        }
        last.assertIsDisplayed().performClick()
        first.assertIsNotDisplayed()
        compose.runOnIdle { generation++ }
        last.performClick()
        assertEquals(listOf(1 to 14, 2 to 14, 3 to 14), choices)
    }

    @Test fun materialScrollOffsetRestoresAndCallbacksStayCurrent() = checkRestoration(DesignSystem.Material)
    @Test fun appleScrollOffsetRestoresAndCallbacksStayCurrent() = checkRestoration(DesignSystem.Apple)
}
