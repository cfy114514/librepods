package me.kavishdevar.librepods.presentation.screens.apple

import android.app.Application
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.text.TextLayoutResult
import me.kavishdevar.librepods.R
import me.kavishdevar.librepods.core.bluetooth.aacp.DiagnosticEntry
import me.kavishdevar.librepods.core.bluetooth.aacp.packet.AACPPacket
import me.kavishdevar.librepods.core.bluetooth.aacp.packet.PacketSummary
import me.kavishdevar.librepods.core.bluetooth.aacp.types.MessageOpcode
import me.kavishdevar.librepods.core.devices.PacketDestination
import me.kavishdevar.librepods.data.app.DesignSystem
import me.kavishdevar.librepods.presentation.ComposeScreenTest
import me.kavishdevar.librepods.presentation.assertReadableText
import me.kavishdevar.librepods.presentation.navigation.LocalEdits
import me.kavishdevar.librepods.presentation.navigation.LocalIsCurrentEntry
import me.kavishdevar.librepods.presentation.navigation.UnsavedEdits
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(ControlsTestRunner::class)
@Config(application = Application::class, sdk = [33, 37], qualifiers = "w360dp-h720dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class DebugScreenTest : ComposeScreenTest() {
    private val kind = MessageOpcode.CAPABILITIES
    private val full = List(256) { PacketSummary(kind, PacketDestination.HOST, it + 1) }

    private fun show(rows: List<AACPPacket>, system: DesignSystem = DesignSystem.Material) {
        val entries = rows.mapIndexed { index, packet -> DiagnosticEntry(index.toLong(), packet) }
        render(system) { DebugScreen(entries, null) { error("Viewing the log must not send anything") } }
    }

    private fun hidden(bytes: Int) = compose.onNodeWithText(
        host.get().resources.getQuantityString(R.plurals.debug_hidden, bytes, bytes)
    )

    private val list get() = compose.onNode(SemanticsMatcher.keyIsDefined(SemanticsActions.ScrollToIndex))
    private val top get() = compose.onNodeWithContentDescription(host.get().getString(R.string.trace_top))
    private val label get() = compose.onNodeWithText(host.get().getString(R.string.debug_send),
        substring = true, useUnmergedTree = true)

    private fun assertFullLabel(label: SemanticsNodeInteraction = this.label, description: String = "Disabled diagnostic action") {
        val layouts = mutableListOf<TextLayoutResult>()
        label.performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
        val actual = layouts.single()
        // A wrap-content centred label reports line positions in the parent's
        // coordinate space. Compare its span to the visible node, allowing for rounding.
        val last = actual.lineCount - 1
        val bounds = label.fetchSemanticsNode().boundsInRoot
        assertEquals(actual.layoutInput.text.length, actual.getLineEnd(last))
        val left = (0..last).minOf { actual.getLineLeft(it) }
        val right = (0..last).maxOf { actual.getLineRight(it) }
        assertTrue("label [$left,$right] in $bounds", right - left <= minOf(bounds.width, actual.size.width.toFloat()) + 1f)
        for (line in 0..last) {
            val bottom = actual.getLineBottom(line)
            assertFalse("$description at ${actual.layoutInput.style.fontSize} in $bounds", actual.isLineEllipsized(line))
            assertTrue("line $line ends at $bottom in $bounds",
                bottom <= minOf(bounds.height, actual.size.height.toFloat()) + 1f)
        }
        label.assertIsDisplayed().assertReadableText(description)
    }

    @Test fun aFullTraceOnlyComposesTheVisibleWindowAndScrollingReachesTheOldestEntry() {
        show(full)
        val count = compose.onAllNodesWithText(kind.name).fetchSemanticsNodes().size
        assertTrue("composed $count entries", count in 1..16)
        hidden(256).assertIsDisplayed()
        hidden(1).assertDoesNotExist()
        snapshot("trace-material")
        list.performScrollToIndex(256)
        hidden(1).assertIsDisplayed()
        top.performClick()
        hidden(256).assertIsDisplayed()
    }

    @Test fun anUnknownReportIsHiddenEvenIfPassedToTheViewDirectly() {
        val bytes = byteArrayOf(0x12, 0x34, 0x56, 0x78)
        show(listOf(AACPPacket.createUnknownPacket(MessageOpcode.INFORMATION, bytes)), DesignSystem.Apple)
        compose.onNodeWithText(bytes.toHexString(), substring = true).assertDoesNotExist()
        hidden(4).assertIsDisplayed()
        snapshot("trace-hidden")
        assertFullLabel()
    }

    @Test fun inspectingOlderRowsPreservesTheirPositionWhenTheLogWraps() {
        var feed by mutableStateOf(full.mapIndexed { i, report -> DiagnosticEntry(i.toLong(), report) })
        render { DebugScreen(feed, null) { error("Unexpected action") } }
        list.performScrollToIndex(100)
        val anchor = hidden(155).assertIsDisplayed().fetchSemanticsNode().boundsInRoot.top
        compose.runOnIdle {
            feed = feed.drop(50) + List(50) {
                DiagnosticEntry(256L + it, PacketSummary(kind, PacketDestination.HOST, 257 + it))
            }
        }
        assertEquals(anchor, hidden(155).assertIsDisplayed().fetchSemanticsNode().boundsInRoot.top, 1f)
        top.performClick()
        hidden(306).assertIsDisplayed()
    }

    @Test @Config(qualifiers = "zh-rCN-w640dp-h300dp-land-night-xhdpi", fontScale = 2f)
    fun scrollingPastTheEditorDoesNotDiscardTextOrItsBackNavigationGuard() {
        val edits = UnsavedEdits()
        val entries = full.mapIndexed { i, packet -> DiagnosticEntry(i.toLong(), packet) }
        render(DesignSystem.Apple) {
            CompositionLocalProvider(LocalEdits provides edits, LocalIsCurrentEntry provides true) {
                DebugScreen(entries, null) { error("Unexpected action") }
            }
        }
        val input = compose.onNode(hasSetTextAction())
        input.performTextInput("A")
        list.performScrollToIndex(254)
        snapshot("trace-zh-landscape")
        assertFalse(edits.canLeave { fail("Left with unsaved changes") })
        edits.resolve(false)
        top.performClick()
        input.assertTextContains("A")
    }

    @Test @Config(qualifiers = "uk-w300dp-h640dp-xhdpi", fontScale = 2f)
    fun emptyLogAndDisabledActionRemainLegibleWithLargeType() {
        show(emptyList())
        top.assertIsNotEnabled()
        row(R.string.trace_empty).assertIsDisplayed()
        snapshot("trace-empty-uk")
        assertFullLabel()
        assertFullLabel(row(R.string.debug_title), "Diagnostic title")
    }
}
