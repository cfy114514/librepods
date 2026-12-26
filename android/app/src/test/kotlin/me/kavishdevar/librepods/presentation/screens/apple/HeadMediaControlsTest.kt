package me.kavishdevar.librepods.presentation.screens.apple

import android.app.Application
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.dp
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlinx.coroutines.flow.MutableStateFlow
import me.kavishdevar.librepods.R
import me.kavishdevar.librepods.core.data.StemAction
import me.kavishdevar.librepods.core.data.apple.AppleMotionReport
import me.kavishdevar.librepods.core.data.apple.HeadMediaActions
import me.kavishdevar.librepods.core.utils.HeadTracking
import me.kavishdevar.librepods.data.app.DesignSystem
import me.kavishdevar.librepods.presentation.ComposeScreenTest
import me.kavishdevar.librepods.presentation.saveSnapshot
import me.kavishdevar.librepods.services.HeadMediaSession
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(ControlsTestRunner::class)
@Config(application = Application::class, sdk = [33, 37], qualifiers = "w390dp-h720dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class HeadMediaControlsTest : ComposeScreenTest() {
    private var actions by mutableStateOf(HeadMediaActions())
    private var available by mutableStateOf(true)
    private var paid by mutableStateOf(true)
    private var visible by mutableStateOf(true)
    private val panel = HeadMediaPanel()
    private val interrupted = MutableStateFlow(false)
    private val reports = MutableStateFlow<AppleMotionReport?>(null)
    private var now = 0L
    private var allowed = true
    private var starts = 0
    private val sent = mutableListOf<StemAction>()

    private fun create(bindings: HeadMediaActions): HeadMediaSession? {
        starts++
        if (!allowed) return null
        return HeadMediaSession(
            bindings, reports, interrupted, current = { allowed && available && paid && !interrupted.value },
            send = { key, _, valid -> valid() && sent.add(key) }, clock = { now }
        )
    }

    private fun show(style: DesignSystem = DesignSystem.Material, font: Float = 1f) {
        render(style, font) {
            Column(Modifier.verticalScroll(rememberScrollState()).padding(16.dp)) {
                if (visible) HeadMediaControls(panel, actions, available, paid, ::create) { actions = it }
            }
        }
    }

    private fun choose(id: Int) = compose.onNode(
        hasAnyAncestor(isDialog()) and hasText(host.get().getString(id))
    )

    private fun click(label: Int) {
        row(label).performScrollTo().assertIsDisplayed().performClick()
        compose.waitForIdle()
    }

    @Test fun appleSessionStopsForCallsAndDoesNotResumeOnItsOwn() {
        show(DesignSystem.Apple)
        assertEquals(0, starts)
        click(R.string.head_media_enable)
        assertNotNull(panel.session)
        assertEquals(1, reports.subscriptionCount.value)
        val tracker = HeadTracking()
        repeat(4) { i ->
            compose.runOnIdle {
                now = i * 200L
                val frame = ByteBuffer.allocate(56).order(ByteOrder.LITTLE_ENDIAN)
                frame.put(9, 6)
                frame.putLong(12, now * 1_000L)
                frame.putShort(20, 1)
                frame.putShort(26, if (i % 2 == 0) 1024 else -1024)
                tracker.updateFromPayload(frame.array(), null)
                reports.value = tracker.motionReport.value
            }
        }
        val text = host.get().getString(R.string.head_media_sent, host.get().getString(R.string.stem_media_next))
        compose.onNodeWithText(text).performScrollTo().assertIsDisplayed()
        assertEquals(listOf(StemAction.NEXT_TRACK), sent)
        snapshot("head-media-playing")
        compose.runOnIdle { interrupted.value = true }
        row(R.string.head_media_unavailable).performScrollTo().assertIsDisplayed()
        compose.runOnIdle { interrupted.value = false }
        compose.waitForIdle()
        assertNull(panel.session)
        assertEquals(0, reports.subscriptionCount.value)
        assertEquals(1, starts)
        compose.onNodeWithText(text).assertDoesNotExist()
    }

    @Test fun testOrUnavailablePreviewCannotStartAndRejectedStartLeavesTheSwitchOff() {
        available = false
        show()
        row(R.string.head_media_enable).assertIsNotEnabled()
        row(R.string.head_media_preview).assertIsDisplayed()
        assertEquals(0, starts)
        compose.runOnIdle { available = true; allowed = false }
        click(R.string.head_media_enable)
        row(R.string.head_media_unavailable).assertIsDisplayed()
        assertNull(panel.session)
        allowed = true
        click(R.string.head_media_enable)
        assertNotNull(panel.session)
        row(R.string.head_media_unavailable).assertDoesNotExist()
        click(R.string.head_media_enable)
        assertNull(panel.session)
        assertEquals(0, reports.subscriptionCount.value)
    }

    @Test fun pausePermissionLossAndRemovalRetireTheSession() {
        show()
        click(R.string.head_media_enable)
        compose.runOnIdle { host.pause().resume() }
        compose.waitForIdle()
        assertNull(panel.session)
        click(R.string.head_media_enable)
        compose.runOnIdle { paid = false }
        row(R.string.head_media_enable).assertIsNotEnabled()
        compose.runOnIdle { paid = true }
        assertNull(panel.session)
        click(R.string.head_media_enable)
        compose.runOnIdle { visible = false }
        compose.waitForIdle()
        assertNull(panel.session)
        assertEquals(0, reports.subscriptionCount.value)
        assertEquals(0, interrupted.subscriptionCount.value)
        assertEquals(3, starts)
    }

    @Test @Config(qualifiers = "zh-rCN-w320dp-h550dp-xhdpi", fontScale = 2f)
    fun twoHundredPercentTextKeepsBothChoicesAndOffReachable() = choices(DesignSystem.Material, 2f)

    @Test @Config(qualifiers = "fr-w360dp-h620dp-night-xhdpi", fontScale = 1.5f)
    fun frenchChooserWorksInTheDark() = choices(DesignSystem.Apple, 1.5f)

    @Test @Config(qualifiers = "pt-w568dp-h300dp-land-hdpi", fontScale = 2f)
    fun longGestureNameCannotHideChoicesInLandscape() {
        show(DesignSystem.Material, 2f)
        click(R.string.head_media_shake)
        choose(R.string.off).performScrollTo().assertIsDisplayed()
        compose.onNode(isDialog()).saveSnapshot("head-media-landscape-end")
        choose(R.string.off).performClick()
        compose.runOnIdle { assertNull(actions.shake) }
    }

    private fun choices(design: DesignSystem, font: Float) {
        show(design, font)
        assertEquals(font, host.get().resources.configuration.fontScale, .001f)
        advanceUiBy(32)
        row(R.string.head_media_title).assertIsDisplayed()
        row(R.string.head_media_nod).assertIsDisplayed()
        snapshot("head-media-$design")
        click(R.string.head_media_nod)
        choose(R.string.stem_media_play_pause).assertIsSelected()
        compose.onNode(isDialog()).saveSnapshot("head-media-$design-picker")
        choose(R.string.stem_volume_up).performScrollTo().assertIsDisplayed().performClick()
        compose.runOnIdle { assertEquals(StemAction.VOLUME_UP, actions.nod) }
        click(R.string.head_media_shake)
        choose(R.string.cancel).performClick()
        compose.runOnIdle { assertEquals(StemAction.NEXT_TRACK, actions.shake) }
        for (label in listOf(R.string.head_media_nod, R.string.head_media_shake)) {
            click(label)
            choose(R.string.off).performScrollTo().assertIsDisplayed().performClick()
        }
        row(R.string.head_media_disabled).performScrollTo().assertIsDisplayed()
        row(R.string.head_media_enable).assertIsNotEnabled()
        assertEquals(HeadMediaActions(null, null), actions)
        click(R.string.head_media_shake)
        choose(R.string.stem_media_previous).performScrollTo().performClick()
        row(R.string.head_media_enable).assertIsEnabled()
        assertEquals(0, starts)
        assertTrue(sent.isEmpty())
    }
}
