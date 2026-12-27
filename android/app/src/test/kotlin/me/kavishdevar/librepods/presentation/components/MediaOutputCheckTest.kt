package me.kavishdevar.librepods.presentation.components

import android.app.Application
import android.os.Looper
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Surface
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.dp
import java.util.concurrent.TimeUnit.SECONDS
import kotlinx.coroutines.CompletableDeferred
import me.kavishdevar.librepods.R
import me.kavishdevar.librepods.data.ConnectionHealthReport
import me.kavishdevar.librepods.data.ConnectionHealthRow
import me.kavishdevar.librepods.data.HealthRowKind
import me.kavishdevar.librepods.data.HealthStatus
import me.kavishdevar.librepods.data.app.DesignSystem
import me.kavishdevar.librepods.presentation.ComposeScreenTest
import me.kavishdevar.librepods.utils.MediaDestination
import me.kavishdevar.librepods.utils.MediaOutputReading
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [33, 37], qualifiers = "w320dp-h720dp-hdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class MediaOutputCheckTest : ComposeScreenTest() {
    private val first = "AA:BB:CC:DD:EE:01"
    private val second = "AA:BB:CC:DD:EE:02"
    private val calls = mutableListOf<String>()
    private val peer = mutableStateOf<String?>(first)
    private val media = mutableStateOf(HealthStatus.CONNECTED)
    private val denied = mutableStateOf(false)
    private val platformTime = mutableStateOf<Long?>(1L)
    private val revision = mutableStateOf(1L)
    private var reply: suspend () -> MediaOutputReading = { MediaOutputReading(MediaDestination.THIS_PAIR) }

    private fun show(design: DesignSystem = DesignSystem.Material, scale: Float = 1f) = render(design, scale) {
        Surface {
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(14.dp)) {
                ConnectionHealthCard(
                    ConnectionHealthReport(
                        peer.value, listOf(
                            ConnectionHealthRow(HealthRowKind.MEDIA, media.value, revision.value),
                            ConnectionHealthRow(HealthRowKind.CALLS, HealthStatus.UNKNOWN)
                        ),
                        permissionRequired = denied.value,
                        checkedAt = platformTime.value
                    ),
                    refreshing = false,
                    onRefresh = { error("Unexpected health refresh") },
                    onAction = { error("Unexpected navigation") },
                    mediaOutput = { address ->
                        MediaOutputCheck(address) {
                            calls.add(it)
                            reply()
                        }
                    }
                )
            }
        }
    }

    private fun checkOutput() = row(R.string.media_output_check).performScrollTo().performClick()

    @Test fun readsOnlyWhenAskedAndNeverKeepsResultsAcrossReplacementsOrPause() {
        show()
        assertTrue(calls.isEmpty())
        row(R.string.connection_health_detail_media).assertDoesNotExist()
        checkOutput()
        row(R.string.media_output_pair).performScrollTo().assertIsDisplayed()
        snapshot("output-matched")
        compose.runOnIdle { revision.value++ }
        row(R.string.media_output_pair).assertDoesNotExist()
        checkOutput()
        row(R.string.media_output_pair).assertExists()
        compose.runOnIdle { host.pause().resume() }
        row(R.string.media_output_pair).assertDoesNotExist()
        compose.runOnIdle { peer.value = second }
        checkOutput()
        row(R.string.media_output_pair).assertExists()
        compose.runOnIdle { peer.value = first }
        row(R.string.media_output_pair).assertDoesNotExist()
        assertEquals(listOf(first, first, second), calls)
    }

    @Test fun lateResultsCannotFollowAReplacedPairOrPermissionLoss() {
        val pending = CompletableDeferred<MediaOutputReading>()
        reply = { pending.await() }
        show()
        checkOutput()
        row(R.string.connection_health_refreshing).assertIsNotEnabled()
        compose.runOnIdle { peer.value = second }
        row(R.string.media_output_check).assertIsEnabled()
        pending.complete(MediaOutputReading(MediaDestination.PHONE, true))
        row(R.string.media_output_phone).assertDoesNotExist()
        row(R.string.media_output_silent).assertDoesNotExist()
        reply = { MediaOutputReading(MediaDestination.OTHER) }
        checkOutput()
        row(R.string.media_output_other).assertExists()
        compose.runOnIdle { denied.value = true }
        row(R.string.media_output_other).assertDoesNotExist()
        row(R.string.media_output_check).assertDoesNotExist()
        compose.runOnIdle { denied.value = false }
        row(R.string.media_output_other).assertDoesNotExist()
        assertEquals(listOf(first, second), calls)
    }

    @Test fun bluetoothOffNoSelectionAndDeniedAccessOfferNoAudioReader() {
        platformTime.value = null
        show()
        row(R.string.media_output_check).assertDoesNotExist()
        compose.runOnIdle {
            platformTime.value = 1L
            media.value = HealthStatus.DISCONNECTED
        }
        row(R.string.connection_health_detail_media).assertExists()
        row(R.string.media_output_check).assertIsEnabled()
        for (state in listOf(HealthStatus.BLUETOOTH_OFF, HealthStatus.NO_DEVICE, HealthStatus.PERMISSION_REQUIRED)) {
            compose.runOnIdle { media.value = state }
            row(R.string.media_output_check).assertDoesNotExist()
        }
        compose.runOnIdle {
            peer.value = null
            media.value = HealthStatus.UNKNOWN
        }
        row(R.string.media_output_check).assertDoesNotExist()
        assertTrue(calls.isEmpty())
    }

    @Test fun failedOrStaleReadsCanBeRetriedButNeverPolled() {
        reply = { throw SecurityException("access changed") }
        show()
        checkOutput()
        row(R.string.media_output_unknown).assertExists()
        shadowOf(Looper.getMainLooper()).idleFor(16, SECONDS)
        compose.mainClock.advanceTimeBy(16_000)
        row(R.string.media_output_unknown).assertDoesNotExist()
        val slow = CompletableDeferred<MediaOutputReading>()
        reply = { slow.await() }
        checkOutput()
        row(R.string.connection_health_refreshing).assertIsNotEnabled()
        shadowOf(Looper.getMainLooper()).idleFor(16, SECONDS)
        slow.complete(MediaOutputReading(MediaDestination.PHONE))
        row(R.string.media_output_check).assertIsEnabled()
        row(R.string.media_output_phone).assertDoesNotExist()
        assertEquals(listOf(first, first), calls)
    }

    @Test fun aBlockedReadDoesNotDisableTheButtonIndefinitely() {
        val stalled = CompletableDeferred<MediaOutputReading>()
        reply = { stalled.await() }
        show()
        checkOutput()
        row(R.string.connection_health_refreshing).assertIsNotEnabled()
        shadowOf(Looper.getMainLooper()).idleFor(16, SECONDS)
        compose.mainClock.advanceTimeBy(16_000)
        row(R.string.media_output_check).assertIsEnabled()
        reply = { MediaOutputReading(MediaDestination.THIS_PAIR) }
        checkOutput()
        stalled.complete(MediaOutputReading(MediaDestination.OTHER))
        row(R.string.media_output_pair).assertExists()
        row(R.string.media_output_other).assertDoesNotExist()
        assertEquals(listOf(first, first), calls)
    }

    @Test
    @Config(qualifiers = "zh-rCN-w320dp-h720dp-hdpi")
    fun mutedChineseAppleResult() = muted(DesignSystem.Apple, 1.5f)

    @Test
    @Config(qualifiers = "de-rDE-w320dp-h690dp-hdpi")
    fun largeGermanResult() = muted(DesignSystem.Material, 2f)

    private fun muted(design: DesignSystem, scale: Float) {
        reply = { MediaOutputReading(MediaDestination.PHONE, true) }
        show(design, scale)
        checkOutput()
        for (label in listOf(
            R.string.connection_health_media, R.string.connection_health_connected,
            R.string.media_output_check, R.string.media_output_phone, R.string.media_output_silent
        )) {
            val layouts = mutableListOf<TextLayoutResult>()
            compose.onNodeWithText(host.get().getString(label), useUnmergedTree = true)
                .performScrollTo().assertIsDisplayed()
                .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
            val layout = layouts.single()
            // A wrap-content button can report the parent's full paragraph width even
            // when its last glyph is inside the text node. Inspect the rendered lines.
            val text = host.get().getString(label)
            assertFalse(text, layout.didOverflowHeight)
            assertEquals(text, text.length, layout.getLineEnd(layout.lineCount - 1))
            for (line in 0 until layout.lineCount) {
                assertFalse(text, layout.isLineEllipsized(line))
                assertTrue(text, layout.getLineLeft(line) >= 0f)
                assertTrue(text, layout.getLineRight(line) <= layout.size.width)
            }
            if (label == R.string.connection_health_connected || label == R.string.connection_health_media) {
                assertTrue(text, layout.lineCount <= 2)
            }
        }
        snapshot("output-muted-$design")
        assertEquals(listOf(first), calls)
    }
}
