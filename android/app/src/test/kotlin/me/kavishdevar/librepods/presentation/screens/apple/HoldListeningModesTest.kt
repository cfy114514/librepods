package me.kavishdevar.librepods.presentation.screens.apple

import android.app.Application
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Surface
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.*
import androidx.compose.ui.unit.dp
import me.kavishdevar.librepods.R
import me.kavishdevar.librepods.data.SharedListeningModes
import me.kavishdevar.librepods.data.app.DesignSystem
import me.kavishdevar.librepods.presentation.ComposeScreenTest
import me.kavishdevar.librepods.presentation.components.ControlUpdateAction
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [33, 37], qualifiers = "w360dp-h740dp-hdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class HoldListeningModesTest : ComposeScreenTest() {
    private val session = mutableStateOf<Long?>(37L)
    private val report = mutableStateOf<Int?>(0x81)
    private val local = mutableStateOf<Int?>(null)
    private val modes = mutableStateOf(listOf(3, 4, 2))
    private val repairs = mutableListOf<Pair<Long, Int>>()
    private val toggles = mutableListOf<Int>()
    private val requests = mutableListOf<Long>()
    private var accepted = true

    private fun show(design: DesignSystem, scale: Float = 1f) = render(design, scale) {
        Surface {
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(16.dp)) {
                val shared = SharedListeningModes.read(report.value?.let { byteArrayOf(it.toByte()) }, modes.value)
                HoldListeningModes(
                    session.value, modes.value, local.value, shared,
                    toggle = { toggles += it },
                    repair = { owner, baseline, selected ->
                        repairs.add(owner to checkNotNull(baseline.replacement(baseline, selected)))
                        accepted
                    },
                    request = { owner -> ControlUpdateAction(null) { requests += owner } }
                )
            }
        }
    }

    private fun node(id: Int) = compose.onNodeWithText(host.get().getString(id))

    private fun tap(id: Int) {
        node(id).performScrollTo().assertIsDisplayed().assertIsEnabled().performClick()
        compose.waitForIdle()
    }

    @Test fun sharedPairIsSentOnceAfterExplicitSaveAndOnlyAReportConfirmsIt() {
        show(DesignSystem.Material)
        node(R.string.stem_list_repair).assertExists()
        node(R.string.off).assertDoesNotExist()
        node(R.string.att_apply).assertIsNotEnabled()
        tap(R.string.transparency)
        node(R.string.transparency).assertIsSelected()
        node(R.string.att_apply).assertIsNotEnabled()
        tap(R.string.noise_cancellation)
        node(R.string.att_apply).assertIsEnabled()
        assertTrue(repairs.isEmpty())
        snapshot("hold-draft")
        tap(R.string.att_undo)
        node(R.string.transparency).assertIsNotSelected()
        node(R.string.att_apply).assertIsNotEnabled()
        tap(R.string.transparency)
        tap(R.string.noise_cancellation)
        tap(R.string.att_apply)
        assertEquals(listOf(37L to 0x87), repairs)
        assertTrue(toggles.isEmpty())
        node(R.string.att_apply).assertIsNotEnabled()
        node(R.string.stem_list_sent).assertExists()
        node(R.string.transparency).assertIsNotSelected()
        node(R.string.noise_cancellation).assertIsNotSelected()
        tap(R.string.control_request)
        assertEquals(listOf(37L), requests)
        compose.runOnIdle { report.value = 0x87 }
        node(R.string.att_apply).assertDoesNotExist()
        node(R.string.stem_list_sent).assertDoesNotExist()
        node(R.string.transparency).assertIsSelected().assertIsNotEnabled()
        node(R.string.noise_cancellation).assertIsSelected().assertIsNotEnabled()
        tap(R.string.adaptive)
        assertEquals(listOf(8), toggles)
    }

    @Test fun aMissingReportDoesNotAuthorizeWritingAndLocalCyclesStayIndependent() {
        report.value = null
        show(DesignSystem.Apple)
        node(R.string.stem_list_unavailable).assertExists()
        node(R.string.transparency).assertIsNotEnabled()
        node(R.string.att_apply).assertDoesNotExist()
        tap(R.string.control_request)
        compose.runOnIdle { session.value = null }
        node(R.string.control_request).assertDoesNotExist()
        node(R.string.transparency).assertIsNotEnabled()
        compose.runOnIdle { local.value = 14 }
        node(R.string.control_request).assertDoesNotExist()
        tap(R.string.adaptive)
        assertEquals(listOf(8), toggles)
        assertEquals(listOf(37L), requests)
        assertTrue(repairs.isEmpty())
    }

    @Test fun ifAnUnusableListPersistsAnotherRepairRequiresChoosingAndSavingAgain() {
        report.value = 1
        modes.value = listOf(1, 3, 4, 2)
        show(DesignSystem.Apple)
        node(R.string.off).assertIsSelected()
        tap(R.string.transparency)
        tap(R.string.att_apply)
        tap(R.string.control_request)
        node(R.string.off).assertIsSelected()
        node(R.string.transparency).assertIsNotSelected()
        node(R.string.att_apply).assertIsNotEnabled()
        tap(R.string.noise_cancellation)
        assertEquals(listOf(37L to 5), repairs)
        tap(R.string.att_apply)
        assertEquals(listOf(37L to 5, 37L to 3), repairs)
    }

    @Test fun changingSessionReportOrAvailabilityDropsTheDraft() {
        show(DesignSystem.Material)
        tap(R.string.transparency)
        tap(R.string.adaptive)
        compose.runOnIdle { session.value = 42 }
        node(R.string.att_apply).assertIsNotEnabled()
        node(R.string.transparency).assertIsNotSelected()
        tap(R.string.transparency)
        compose.runOnIdle { report.value = 0x83 }
        node(R.string.transparency).assertIsNotSelected()
        node(R.string.noise_cancellation).assertIsSelected()
        tap(R.string.adaptive)
        compose.runOnIdle { modes.value = listOf(3, 2) }
        node(R.string.adaptive).assertDoesNotExist()
        node(R.string.att_apply).assertIsNotEnabled()
        tap(R.string.transparency)
        tap(R.string.att_apply)
        assertEquals(listOf(42L to 0x87), repairs)
    }

    @Test @Config(qualifiers = "zh-rCN-w320dp-h610dp-hdpi")
    fun failedSendsRetainSelectionAndPermitRetryAtLargeFontSizes() {
        accepted = false
        report.value = 4
        show(DesignSystem.Apple, scale = 2f)
        tap(R.string.noise_cancellation)
        tap(R.string.att_apply)
        node(R.string.control_request_unsent).performScrollTo().assertIsDisplayed()
        node(R.string.stem_list_sent).assertDoesNotExist()
        snapshot("hold-send-failed")
        accepted = true
        tap(R.string.att_apply)
        assertEquals(listOf(37L to 6, 37L to 6), repairs)
        node(R.string.stem_list_sent).assertExists()
        assertTrue(requests.isEmpty())
    }
}
