package me.kavishdevar.librepods.presentation.screens.apple

import android.app.Application
import android.os.Looper
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performSemanticsAction
import java.util.concurrent.TimeUnit
import me.kavishdevar.librepods.core.bluetooth.aacp.types.ControlCommandIdentifier
import me.kavishdevar.librepods.core.devices.AppleState
import me.kavishdevar.librepods.presentation.AccessoryScreenTest
import me.kavishdevar.librepods.presentation.testAppleSettings
import me.kavishdevar.librepods.presentation.viewmodel.AppleUiState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(ControlsTestRunner::class)
@Config(application = Application::class, sdk = [33, 37], qualifiers = "w410dp-h920dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class AdaptiveStrengthUiTest : AccessoryScreenTest() {
    private val id = ControlCommandIdentifier.AUTO_ANC_STRENGTH
    private val writes = mutableListOf<Int>()
    private var visible by mutableStateOf(true)
    private var reported by mutableStateOf<Int?>(60)
    private var premium by mutableStateOf(true)
    private var session by mutableStateOf<Long?>(101L)
    private val progress = SemanticsMatcher.keyIsDefined(SemanticsProperties.ProgressBarRangeInfo)
    private val slider get() = compose.onNode(progress)

    private fun show() {
        val peer = device("AirPods Pro 3")
        render {
            if (visible) {
                val controls = buildMap {
                    put(ControlCommandIdentifier.LISTENING_MODE, byteArrayOf(4))
                    reported?.let { put(id, byteArrayOf(it.toByte())) }
                }
                testAppleSettings(
                    AppleUiState(state = AppleState(controlStates = controls),
                        metadata = peer.metadata.value, isPremium = premium),
                    peer,
                    session = session,
                    writeInt = { command, value -> assertEquals(id, command); writes.add(value) }
                ) { error("Unrelated write") }
            }
        }
        compose.onNode(hasScrollToIndexAction()).performScrollToNode(progress)
        slider.assertIsDisplayed()
    }

    private fun change(to: Float) {
        slider.performSemanticsAction(SemanticsActions.SetProgress) { assertTrue(it(to)) }
        compose.mainClock.advanceTimeByFrame()
    }

    // This empty Compose rule hosts an Activity built by Robolectric. LaunchedEffect's
    // delay runs on the Android main looper, independently of the test frame clock.
    private fun advance(millis: Long) {
        var remaining = millis
        while (remaining > 0) {
            val step = minOf(remaining, 16L)
            compose.waitForIdle()
            shadowOf(Looper.getMainLooper()).idleFor(step, TimeUnit.MILLISECONDS)
            compose.mainClock.advanceTimeBy(step, ignoreFrameDuration = true)
            remaining -= step
        }
        compose.waitForIdle()
    }

    private fun value() = slider.fetchSemanticsNode().config[SemanticsProperties.ProgressBarRangeInfo].current

    @Test fun exitDuringDebounceWritesOnlyTheLastUserChoice() {
        show()
        assertEquals(40f, value(), 0f)
        snapshot("adaptive-slider")
        compose.mainClock.autoAdvance = false
        change(24f)
        change(75f)
        compose.runOnIdle { visible = false }
        compose.mainClock.autoAdvance = true
        compose.waitForIdle()
        assertEquals(listOf(25), writes)
    }

    @Test fun accessLostBeforeDeliveryCancelsTheGesture() {
        show()
        compose.mainClock.autoAdvance = false
        change(78f)
        compose.runOnIdle { premium = false }
        compose.mainClock.autoAdvance = true
        compose.waitForIdle()
        assertTrue(writes.isEmpty())
    }

    @Test fun initialValuesAndIncomingReportsNeverChangeTheDevice() {
        reported = null
        show()
        assertEquals(50f, value(), 0f)
        for (amount in listOf(0, 42, 100)) {
            compose.runOnIdle { reported = amount }
            assertEquals(100f - amount, value(), 0f)
        }
        compose.runOnIdle { visible = false }
        compose.waitForIdle()
        assertTrue(writes.isEmpty())
    }

    @Test fun unconfirmedValueRollsBackButDoesNotResendOnLeave() {
        show()
        compose.mainClock.autoAdvance = false
        change(77f)
        advance(200)
        assertEquals(listOf(23), writes)
        assertEquals(77f, value(), 0f)
        advance(800)
        assertEquals(40f, value(), 0f)
        compose.runOnIdle { visible = false }
        compose.mainClock.autoAdvance = true
        compose.waitForIdle()
        assertEquals(listOf(23), writes)
    }

    @Test fun rapidReconnectDiscardsTheOldEditEvenWithoutAnIntermediateFrame() {
        show()
        compose.mainClock.autoAdvance = false
        change(24f)
        compose.runOnIdle { session = 102L; reported = 85 }
        advance(180)
        assertTrue(writes.isEmpty())
        assertEquals(15f, value(), 0f)
        change(100f)
        compose.runOnIdle { visible = false }
        compose.mainClock.autoAdvance = true
        compose.waitForIdle()
        assertEquals(listOf(0), writes)
    }

    @Test fun disconnectedEditorIsReadOnlyAndDoesNotReplayADraft() {
        show()
        compose.mainClock.autoAdvance = false
        change(68f)
        compose.runOnIdle { session = null }
        advance(200)
        slider.assertIsNotEnabled()
        compose.runOnIdle { session = 102L }
        compose.mainClock.autoAdvance = true
        compose.waitForIdle()
        assertEquals(40f, value(), 0f)
        assertTrue(writes.isEmpty())
    }

    @Test fun lateEchoFromAnEarlierChangeDoesNotReplaceTheLastGesture() {
        show()
        compose.mainClock.autoAdvance = false
        change(77f)
        advance(180)
        change(16f)
        compose.runOnIdle { reported = 23 }
        advance(48)
        assertEquals(16f, value(), 0f)
        advance(150)
        compose.runOnIdle { reported = 84 }
        compose.mainClock.autoAdvance = true
        compose.waitForIdle()
        assertEquals(16f, value(), 0f)
        assertEquals(listOf(23, 84), writes)
    }
}
