package me.kavishdevar.librepods.presentation.screens.apple

import android.app.Application
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.dp
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.cos
import kotlin.math.sin
import me.kavishdevar.librepods.R
import me.kavishdevar.librepods.core.utils.HeadTracking
import me.kavishdevar.librepods.data.app.DesignSystem
import me.kavishdevar.librepods.presentation.ComposeScreenTest
import me.kavishdevar.librepods.presentation.assertReadableText
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(ControlsTestRunner::class)
@Config(application = Application::class, sdk = [33, 37], qualifiers = "en-w390dp-h770dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class MotionPreviewUiTest : ComposeScreenTest() {
    private val tracker = HeadTracking()
    private fun step(i: Int) {
        val data = ByteArray(56)
        ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN).apply {
            put(9, 6)
            putLong(12, 40_000L * i)
            putShort(20, 300)
            putShort(22, (i * 155).toShort())
            putShort(24, (i * -35).toShort())
            putShort(26, (1200 * sin(i / 4.0)).toInt().toShort())
            putShort(30, (1000 * cos(i / 5.0)).toInt().toShort())
        }
        assertTrue(tracker.updateFromPayload(data, null))
    }

    @Test fun lightThemeRendersReadableAxes() = checkPlot(DesignSystem.Material, 1f)

    @Test @Config(qualifiers = "zh-rCN-w320dp-h620dp-xhdpi")
    fun doubleSizeMetricsDoNotDisplaceTheGraphOrRecenterButton() = checkPlot(DesignSystem.Apple, 2f)

    @Test @Config(qualifiers = "de-w320dp-h600dp-night-xxhdpi")
    fun nightThemeUsesTheSelectedDecimalSeparator() = checkPlot(DesignSystem.Material, 1.7f)

    private fun checkPlot(design: DesignSystem, font: Float) {
        step(0)
        render(design, font) {
            Column(Modifier.verticalScroll(rememberScrollState()).padding(16.dp)) {
                PitchYawRatePlot(tracker)
                Spacer(Modifier.height(16.dp))
                QuaternionVisualizer(tracker)
            }
        }
        for (i in 1..40) compose.runOnIdle { step(i) }
        compose.mainClock.autoAdvance = false
        advanceUiBy(200)
        compose.mainClock.autoAdvance = true
        val report = tracker.motionReport.value!!
        compose.onNodeWithText(host.get().getString(R.string.motion_yaw, report.yawRate)).assertIsDisplayed()
        compose.onNodeWithText(host.get().getString(R.string.motion_pitch, report.pitchRate)).assertIsDisplayed()
        val title = mutableListOf<TextLayoutResult>()
        row(R.string.angular_velocity).performSemanticsAction(SemanticsActions.GetTextLayoutResult) {
            assertTrue(it(title))
        }
        assertEquals(1, title.single().lineCount)
        val locale = host.get().resources.configuration.locales[0]
        snapshot("motion-$design-${locale.language}")
        compose.onNodeWithTag("MotionChart").assertIsDisplayed().assertHeightIsAtLeast(140.dp)
        row(R.string.motion_center).performScrollTo().assertIsDisplayed().assertHeightIsAtLeast(48.dp)
        snapshot("recenter-$design-${locale.language}")
        val value = String.format(locale, "%+.2f", tracker.headQuaternion.value[1])
        val axis = compose.onNodeWithText(value)
        val text = mutableListOf<TextLayoutResult>()
        axis.performScrollTo().performSemanticsAction(SemanticsActions.GetTextLayoutResult) { assertTrue(it(text)) }
        assertEquals(1, text.single().lineCount)
        val layout = text.single()
        // A wrapped Text can retain the full row's paragraph width. Check the actual glyph run.
        assertFalse(layout.isLineEllipsized(0))
        assertEquals(value.length, layout.getLineEnd(0))
        assertTrue(layout.getLineLeft(0) >= -1f)
        assertTrue(layout.getLineRight(0) <= layout.size.width + 1f)
        assertFalse(layout.didOverflowHeight)
        axis.assertReadableText("Head rotation component")
        val current = tracker.motionReport.value!!.quaternion
        row(R.string.motion_center).performScrollTo().performClick()
        compose.runOnIdle {
            assertArrayEquals(current.toFloatArray(), tracker.referenceQuaternion.value, 0f)
            assertArrayEquals(floatArrayOf(0f, 0f, 0f, 1f), tracker.headQuaternion.value, 0f)
        }
    }
}
