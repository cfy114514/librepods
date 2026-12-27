package me.kavishdevar.librepods.presentation.components

import android.app.Application
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Surface
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.*
import me.kavishdevar.librepods.R
import me.kavishdevar.librepods.core.bluetooth.ble.BLEManager.ScanStatus
import me.kavishdevar.librepods.core.devices.AirPodsModel
import me.kavishdevar.librepods.core.devices.ConnectionState
import me.kavishdevar.librepods.data.ConnectionHealthReport
import me.kavishdevar.librepods.data.ConnectionHealthRow
import me.kavishdevar.librepods.data.HealthBackgroundPolicy
import me.kavishdevar.librepods.data.HealthRowKind
import me.kavishdevar.librepods.data.HealthStatus
import me.kavishdevar.librepods.data.app.DesignSystem
import me.kavishdevar.librepods.presentation.ComposeScreenTest
import me.kavishdevar.librepods.presentation.assertReadableText
import me.kavishdevar.librepods.presentation.screens.settings.SupportDevice
import me.kavishdevar.librepods.presentation.screens.settings.SupportReport
import me.kavishdevar.librepods.presentation.screens.settings.TroubleshootingScreen
import me.kavishdevar.librepods.repository.LoadStatus
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [33, 37], qualifiers = "w360dp-h780dp-hdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class RepeatedReconnectsUiTest : ComposeScreenTest() {
    private val links = listOf(
        ConnectionHealthRow(HealthRowKind.MEDIA, HealthStatus.CONNECTED),
        ConnectionHealthRow(HealthRowKind.CALLS, HealthStatus.CONNECTED, repeatedReconnects = true),
        ConnectionHealthRow(HealthRowKind.CONTROL, HealthStatus.RECEIVING_DATA),
        ConnectionHealthRow(HealthRowKind.SERVICE, HealthStatus.SERVICE_RESPONDING)
    )

    @Test fun recurrenceAndCurrentStatusBelongToOneAccessibleRowAndExpireTogetherOnRefresh() {
        val visible = mutableStateOf(links)
        render(DesignSystem.Material) {
            Surface {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    ConnectionHealthCard(ConnectionHealthReport(null, visible.value), false,
                        onRefresh = { visible.value = links.map { it.copy(repeatedReconnects = false) } },
                        onAction = { error("Only a refresh was requested") })
                }
            }
        }
        val text = host.get().getString(R.string.connection_health_repeated)
        row(R.string.connection_health_calls).assert(hasText(text))
            .assert(hasText(host.get().getString(R.string.connection_health_connected)))
        row(R.string.connection_health_media).assert(!hasText(text))
        compose.onNodeWithText(text, useUnmergedTree = true)
            .performScrollTo().assertIsDisplayed().assertReadableText("Reconnect notice")
        snapshot("reconnections-card")
        row(R.string.connection_health_refresh).performScrollTo().performClick()
        compose.onNodeWithText(text).assertDoesNotExist()
        row(R.string.connection_health_calls).assert(hasText(host.get().getString(R.string.connection_health_connected)))
    }

    @Test @Config(qualifiers = "zh-rCN-w320dp-h640dp-hdpi")
    fun disconnectedPairRetainsAReviewableReportAndTheSavedTextMatchesThePreview() {
        val device = SupportDevice(AirPodsModel.AIRPODS_PRO_3, ConnectionState.DISCONNECTED,
            links.associate { it.kind to if (it.kind == HealthRowKind.CONTROL) HealthStatus.DISCONNECTED else it.status },
            setOf(HealthRowKind.CALLS))
        val report = SupportReport(37, true, true, true, HealthBackgroundPolicy.UNRESTRICTED, true,
            ScanStatus.LISTENING, LoadStatus.READY, listOf(device))
        val writes = mutableListOf<String>()
        render(DesignSystem.Apple, 1.8f) {
            TroubleshootingScreen(report, false, false, false, null, onRefresh = {}, onSettings = {},
                onStart = { error("Unrequested service start") }, onSave = writes::add)
        }
        row(R.string.support_repeated).assertIsDisplayed()
        val notice = host.get().getString(R.string.connection_health_repeated)
        compose.onNodeWithText(notice, substring = true).performScrollTo().assertIsDisplayed()
        row(R.string.connection_health_calls).assertIsDisplayed()
        snapshot("reconnections-troubleshoot-zh")
        val media = row(R.string.connection_health_media).performScrollTo().fetchSemanticsNode().boundsInRoot
        val state = row(R.string.connection_health_connected).fetchSemanticsNode().boundsInRoot
        assertTrue("Media status should fit below its label at large scales", state.top >= media.bottom)
        assertTrue(writes.isEmpty())
        compose.onNodeWithText(report.text()).assertExists()
        row(R.string.support_save).performScrollTo().performClick()
        assertEquals(listOf(report.text()), writes)
    }

    @Test fun materialReadOnlyStatusesKeepNormalTextContrast() {
        val device = SupportDevice(AirPodsModel.AIRPODS_PRO_3, ConnectionState.CONNECTED,
            links.associate { it.kind to it.status }, setOf(HealthRowKind.CALLS))
        val report = SupportReport(37, true, true, true, HealthBackgroundPolicy.UNRESTRICTED, true,
            ScanStatus.LISTENING, LoadStatus.READY, listOf(device))
        render(DesignSystem.Material) {
            TroubleshootingScreen(report, false, false, false, null, {}, {}, {}, {})
        }
        val notice = compose.onNodeWithText(host.get().getString(R.string.connection_health_repeated),
            substring = true, useUnmergedTree = true)
        notice.performScrollTo().assertIsDisplayed()
        snapshot("reconnections-troubleshoot-material")
        notice.assertReadableText("Read-only status")
        compose.onNodeWithText(host.get().getString(R.string.connection_health_calls), useUnmergedTree = true)
            .assertReadableText("Call profile label")
    }
}
