package me.kavishdevar.librepods.presentation.components

import android.app.Application
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Surface
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import me.kavishdevar.librepods.R
import me.kavishdevar.librepods.core.bluetooth.aacp.ControlUpdateStatus
import me.kavishdevar.librepods.data.ConnectionHealthReport
import me.kavishdevar.librepods.data.ConnectionHealthRow
import me.kavishdevar.librepods.data.HealthRowKind
import me.kavishdevar.librepods.data.HealthStatus
import me.kavishdevar.librepods.data.app.DesignSystem
import me.kavishdevar.librepods.presentation.ComposeScreenTest
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [33, 37], qualifiers = "w360dp-h720dp-hdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ControlUpdateActionTest : ComposeScreenTest() {
    private var contacts = 0
    private var reads = 0
    private val status = mutableStateOf<ControlUpdateStatus?>(null)
    private val control = mutableStateOf(HealthStatus.STALE)
    private val denied = mutableStateOf(false)

    private fun show(design: DesignSystem = DesignSystem.Material, scale: Float = 1f) = render(design, scale) {
        Surface {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                val report = ConnectionHealthReport(
                    peer = null,
                    rows = listOf(
                        ConnectionHealthRow(HealthRowKind.MEDIA, HealthStatus.STALE),
                        ConnectionHealthRow(HealthRowKind.CONTROL, control.value)
                    ),
                    permissionRequired = denied.value
                )
                ConnectionHealthCard(
                    report, false, onRefresh = { reads++ }, onAction = {},
                    controlUpdate = status.value,
                    onRequestControls = {
                        contacts++
                        status.value = ControlUpdateStatus.WAITING
                    }
                )
            }
        }
    }

    private fun node(id: Int) = compose.onNodeWithText(host.get().getString(id))

    @Test fun passiveRefreshDoesNotContactTheHeadphonesAndOneCheckDoesNotRepeat() {
        show()
        val button = node(R.string.control_request)
        node(R.string.connection_health_refresh).performScrollTo().performClick()
        compose.runOnIdle {
            assertEquals(1, reads)
            assertEquals(0, contacts)
        }
        button.performScrollTo().assertIsEnabled().performClick()
        button.assertIsNotEnabled()
        node(R.string.control_request_waiting).assertExists()
        compose.runOnIdle { status.value = ControlUpdateStatus.RECEIVED }
        node(R.string.connection_health_detail_control_stale).assertDoesNotExist()
        node(R.string.connection_health_receiving).assertExists()
        node(R.string.connection_health_stale).assertExists()
        node(R.string.control_request_received).assertIsDisplayed()
        button.assertIsNotEnabled()
        snapshot("control-received")
        compose.runOnIdle { status.value = null }
        button.assertIsEnabled()
        assertEquals(1, contacts)
    }

    @Test fun onlyAnActiveControlChannelOffersTheCheckAndPermissionLossHidesIt() {
        show(DesignSystem.Apple)
        val button = node(R.string.control_request)
        for (state in HealthStatus.entries) {
            compose.runOnIdle { control.value = state }
            if (state in listOf(HealthStatus.STALE, HealthStatus.RECEIVING_DATA, HealthStatus.WAITING_FOR_DATA)) {
                button.assertIsEnabled()
                compose.runOnIdle { denied.value = true }
                button.assertDoesNotExist()
                compose.runOnIdle { denied.value = false }
            } else button.assertDoesNotExist()
        }
        assertEquals(0, contacts)
    }

    @Test @Config(qualifiers = "zh-rCN-w320dp-h610dp-hdpi")
    fun largeTextKeepsTimeoutAndSendErrorsDistinctAndAnnouncesTheResult() {
        show(DesignSystem.Apple, 2f)
        node(R.string.control_request).performScrollTo().assertIsDisplayed().performClick()
        for ((value, id) in listOf(
            ControlUpdateStatus.NO_REPLY to R.string.control_request_quiet,
            ControlUpdateStatus.NOT_SENT to R.string.control_request_unsent
        )) {
            compose.runOnIdle { status.value = value }
            node(id).performScrollTo().assertIsDisplayed().assert(
                SemanticsMatcher.expectValue(SemanticsProperties.LiveRegion, LiveRegionMode.Polite)
            )
            node(R.string.control_request_received).assertDoesNotExist()
            if (value == ControlUpdateStatus.NO_REPLY) snapshot("control-timeout")
        }
        assertEquals(1, contacts)
    }
}
