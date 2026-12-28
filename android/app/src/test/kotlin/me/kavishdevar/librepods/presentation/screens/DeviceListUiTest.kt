package me.kavishdevar.librepods.presentation.screens

import android.app.Application
import android.content.Context
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertHasNoClickAction
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.dp
import kotlin.time.Instant
import me.kavishdevar.librepods.R
import me.kavishdevar.librepods.core.bluetooth.MacAddress
import me.kavishdevar.librepods.core.bluetooth.aacp.types.ControlCommandIdentifier
import me.kavishdevar.librepods.core.bluetooth.aacp.types.MagicKeyType
import me.kavishdevar.librepods.core.data.apple.BuddyState
import me.kavishdevar.librepods.core.data.heartrate.HeartRateSample
import me.kavishdevar.librepods.core.devices.AirPodsModel
import me.kavishdevar.librepods.core.devices.AppleDevice
import me.kavishdevar.librepods.core.devices.AppleState
import me.kavishdevar.librepods.core.devices.BatteryComponent
import me.kavishdevar.librepods.core.devices.BatterySource
import me.kavishdevar.librepods.core.devices.BatteryStatus
import me.kavishdevar.librepods.core.devices.ConnectionState
import me.kavishdevar.librepods.data.app.DesignSystem
import me.kavishdevar.librepods.presentation.AccessoryScreenTest
import me.kavishdevar.librepods.presentation.screens.apple.ControlsTestRunner
import me.kavishdevar.librepods.presentation.utils.LocalDebugMode
import me.kavishdevar.librepods.services.AudioCheckStatus
import me.kavishdevar.librepods.services.Reconnect
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(ControlsTestRunner::class)
@Config(application = Application::class, sdk = [33, 37], qualifiers = "w390dp-h844dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class DeviceListUiTest : AccessoryScreenTest() {
    @Test fun offlineMaxReadsItsOwnStoredZeroWithoutReplayingACaseOrAChargeIcon() {
        val app = RuntimeEnvironment.getApplication()
        val address = "02:00:00:00:00:EC"
        val now = System.currentTimeMillis()
        app.getSharedPreferences("battery_history_0200000000EC", Context.MODE_PRIVATE).edit()
            .putString("address", address).putInt("version", 1)
            .putInt("level_1", 0).putLong("seen_1", now)
            .putInt("level_8", 72).putLong("seen_8", now)
            .apply()
        val max = device("Studio", AirPodsModel.AIRPODS_MAX_USBC, ConnectionState.DISCONNECTED, slot = 0xEC)
        fun history(enabled: Boolean) = max.loadInitialState(max.state.value,
            max.settings.value.copy(showBatteryHistory = enabled), max.metadata.value)
        history(true)
        show(DesignSystem.Material, max)
        compose.waitUntil(timeoutMillis = 5_000) { max.aacp.widgetReadings().single().historical }
        val stored = max.aacp.widgetReadings().single()
        assertEquals(0, stored.level)
        assertEquals(false, stored.charging)
        row(R.string.battery_history).assertIsDisplayed()
        row(R.string.not_connected).assertIsDisplayed()
        compose.onNodeWithText(app.getString(R.string.headphones) + " 0%", substring = true).assertIsDisplayed()
        compose.onNodeWithText("72%", substring = true).assertDoesNotExist()
        snapshot("device-headset-history")
        compose.runOnIdle { history(false) }
        row(R.string.battery_history).assertDoesNotExist()
        assertEquals(null, max.aacp.widgetReadings().single().level)
    }

    private val debug = mutableStateOf(false)
    private val rows = mutableStateOf<List<AppleDevice>>(emptyList())
    private val access = mutableStateOf<Map<MacAddress, Reconnect>>(emptyMap())
    private val opened = mutableListOf<MacAddress>()
    private val searched = mutableListOf<MacAddress>()
    private val toggles = mutableListOf<Triple<AppleDevice, ConnectionState, Long>>()
    private var settingsRequests = 0

    private fun show(design: DesignSystem, vararg devices: AppleDevice, split: Boolean = false, fontScale: Float = 1f) {
        rows.value = devices.toList()
        render(design, fontScale) {
            CompositionLocalProvider(LocalDebugMode provides debug.value) {
                DeviceListContent(
                    devices = rows.value,
                    reconnects = access.value,
                    splitPane = split,
                    isPremium = true,
                    prompt = null,
                    showCompatibilityWarning = false,
                    guideAction = {},
                    navigateToAppSettings = { settingsRequests++ },
                    navigateToDevice = { opened.add(it) },
                    navigateToFinder = { searched.add(it) },
                    navigateToHeartRateScreen = { error("Unexpected heart rate navigation") },
                    toggleConnection = { device, state, session -> toggles.add(Triple(device, state, session)) }
                )
            }
        }
    }

    private fun icon(id: Int) = compose.onNodeWithContentDescription(host.get().getString(id))

    @Test @Config(qualifiers = "zh-rCN-w360dp-h720dp-hdpi")
    fun checkConnectedAudioInApple() = checkAudio(DesignSystem.Apple, 1f)

    @Test @Config(qualifiers = "w320dp-h500dp-hdpi")
    fun checkConnectedAudioWithLargeTextInMaterial() = checkAudio(DesignSystem.Material, 1.5f)

    private fun checkAudio(design: DesignSystem, scale: Float) {
        val prompt = mutableStateOf<DeviceListPrompt?>(DeviceListPrompt.PAIR)
        val state = mutableStateOf(AudioCheckStatus.IDLE)
        var checks = 0
        var settings = 0
        render(design, scale) {
            DeviceListContent(
                devices = emptyList(), splitPane = false, isPremium = true,
                prompt = prompt.value, showCompatibilityWarning = false,
                guideAction = { settings++ },
                navigateToAppSettings = {}, navigateToDevice = {},
                navigateToHeartRateScreen = {}, toggleConnection = { _, _, _ -> }, navigateToFinder = {},
                audioCheck = state.value, checkAudio = {
                    checks++
                    state.value = AudioCheckStatus.CHECKING
                }
            )
        }
        row(R.string.devices_pair).assertIsDisplayed()
        row(R.string.devices_check).performScrollTo().assertIsDisplayed().performClick()
        row(R.string.devices_checking).performScrollTo().assertIsDisplayed()
        row(R.string.devices_check).assertIsNotEnabled()
        row(R.string.devices_settings).performScrollTo().assertIsEnabled().performClick()
        compose.runOnIdle {
            assertEquals(1, checks)
            assertEquals(1, settings)
        }
        for ((result, message) in listOf(
            AudioCheckStatus.NO_AUDIO to R.string.devices_check_no_audio,
            AudioCheckStatus.INCOMPLETE to R.string.devices_check_incomplete,
            AudioCheckStatus.NO_SERVICE to R.string.devices_check_no_service,
        )) {
            compose.runOnIdle { state.value = result }
            row(message).performScrollTo().assertIsDisplayed()
            row(R.string.devices_pair_detail).assertDoesNotExist()
            row(R.string.devices_check).performScrollTo().assertIsEnabled().assertIsDisplayed()
        }
        snapshot("device-check-$design")
        for (other in DeviceListPrompt.entries.filter { it != DeviceListPrompt.PAIR } + null) {
            compose.runOnIdle { prompt.value = other }
            row(R.string.devices_check).assertDoesNotExist()
            row(R.string.devices_check_no_service).assertDoesNotExist()
        }
    }

    @Test @Config(qualifiers = "zh-rCN-w390dp-h860dp-hdpi")
    fun deviceCardUsesTheLocalHeartRateFormatOnlyUntilTheReadingExpires() {
        val sample = HeartRateSample(123, Instant.fromEpochMilliseconds(1_700_000_000_000))
        val live = AppleState(hrmState = BuddyState.ACTIVE, currentHeartRate = sample)
        val pair = device("Buds", state = live)
        show(DesignSystem.Apple, pair)
        val label = compose.onNodeWithText("每分钟 123 次")
        label.assertIsDisplayed()
        compose.runOnIdle {
            pair.loadInitialState(live.copy(hrmState = BuddyState.WAITING, currentHeartRate = null),
                pair.settings.value, pair.metadata.value)
        }
        label.assertDoesNotExist()
        row(R.string.heart_rate).assertIsDisplayed()
    }

    @Test @Config(qualifiers = "zh-rCN-w360dp-h720dp-hdpi")
    fun findWorksOfflineWithoutConnectingAndDisappearsIfPairingDataIsLost() {
        val pair = device("客厅", connection = ConnectionState.DISCONNECTED)
        fun saved(size: Int) = pair.loadInitialState(
            AppleState(magicKeys = mapOf(MagicKeyType.ENC_KEY to ByteArray(size))),
            pair.settings.value, pair.metadata.value
        )
        saved(15)
        show(DesignSystem.Material, pair)
        row(R.string.find_nearby).assertDoesNotExist()
        compose.runOnIdle { saved(16) }
        val action = row(R.string.find_nearby)
        action.assertIsDisplayed()
        compose.onNodeWithContentDescription(host.get().getString(R.string.find_nearby) + " · 客厅")
            .assertHasClickAction()
        snapshot("nearby-list")
        action.performClick()
        assertEquals(listOf(pair.macAddress), searched)
        assertEquals(emptyList<MacAddress>(), opened)
        assertEquals(0, toggles.size)
        assertEquals(ConnectionState.DISCONNECTED, pair.connectionState.value)
        compose.runOnIdle { saved(0) }
        action.assertDoesNotExist()
    }

    @Test @Config(sdk = [37], qualifiers = "zh-rCN-w320dp-h720dp-xhdpi")
    fun exactAssociationEnablesTheRowAndIconAndFailureAllowsRetryAfterAnotherLoss() {
        val pair = device("Studio", connection = ConnectionState.DISCONNECTED)
        val next = device("Desk", connection = ConnectionState.DISCONNECTED)
        fun update(value: Reconnect?) = compose.runOnIdle {
            access.value = if (value != null) mapOf(pair.macAddress to value) else emptyMap()
        }
        show(DesignSystem.Material, pair, next, fontScale = 1.65f)
        compose.onNodeWithText("Studio").assertHasNoClickAction()
        update(Reconnect.Ready)
        compose.onNodeWithText("Desk").assertHasNoClickAction()
        row(R.string.nearby_tap_to_connect).assertIsDisplayed().performClick()
        val before = pair.aacp.sessionId
        assertEquals(Triple(pair, ConnectionState.DISCONNECTED, before), toggles.single())
        update(Reconnect.Pending)
        row(R.string.connecting).assertIsDisplayed()
        compose.onNodeWithText("Studio").assertHasNoClickAction()
        compose.onNodeWithContentDescription("Studio").assertDoesNotExist()
        snapshot("devices-reconnecting")
        update(Reconnect.Failed)
        row(R.string.bluetooth_reconnect_failed).assertIsDisplayed()
        snapshot("devices-retry")
        compose.runOnIdle { pair.linkLost() }
        compose.onNodeWithContentDescription("Studio").assertIsDisplayed().performClick()
        assertEquals(false, before == pair.aacp.sessionId)
        assertEquals(listOf(before, pair.aacp.sessionId), toggles.map { it.third })
        update(null)
        compose.onNodeWithText("Studio").assertHasNoClickAction()
        compose.onNodeWithContentDescription("Studio").assertDoesNotExist()
    }

    @Test @Config(sdk = [37])
    fun pendingAudioOverridesAnAdvertisementButNeverHidesTheActiveSession() {
        val pair = device("Studio", connection = ConnectionState.AVAILABLE)
        val live = device("Desk")
        access.value = listOf(pair, live).associate { it.macAddress to Reconnect.Pending }
        show(DesignSystem.Apple, pair, live)
        row(R.string.connecting).assertIsDisplayed()
        compose.onNodeWithText("Studio").assertHasNoClickAction()
        compose.onNodeWithText("Desk").performClick()
        assertEquals(listOf(live.macAddress), opened)
        compose.runOnIdle { access.value = mapOf(pair.macAddress to Reconnect.Failed) }
        row(R.string.bluetooth_reconnect_failed).assertIsDisplayed()
        compose.runOnIdle { access.value = emptyMap() }
        row(R.string.nearby_tap_to_connect).assertIsDisplayed()
        compose.onNodeWithText("Studio").performClick()
        assertEquals(Triple(pair, ConnectionState.AVAILABLE, pair.aacp.sessionId), toggles.single())
    }

    @Test fun nearbyBatteriesDoNotImplyAControlConnection() {
        val nearby = device("Studio", connection = ConnectionState.AVAILABLE, state = AppleState(
            battery = setOf(charge(BatteryComponent.CASE, 65))
        ))
        show(DesignSystem.Material, nearby, fontScale = 1.65f)
        compose.onNodeWithText("65%", substring = true, useUnmergedTree = true).assertIsDisplayed()
        row(R.string.nearby_tap_to_connect).assertIsDisplayed()
        icon(R.string.transparency).assertDoesNotExist()
        snapshot("devices-nearby")
        compose.onNodeWithText("Studio").performClick()
        assertEquals(Triple(nearby, ConnectionState.AVAILABLE, nearby.aacp.sessionId), toggles.single())
    }

    @Test fun awaitingFirstBatteryAndModeAreNotDisconnectedOrNoiseCancelling() {
        val first = device("Office")
        show(DesignSystem.Apple, first)
        row(R.string.island_connected_text).assertIsDisplayed()
        row(R.string.not_connected).assertDoesNotExist()
        icon(R.string.noise_cancellation).assertIsNotSelected()
        icon(R.string.transparency).assertIsNotSelected()
        compose.onNodeWithText("Office").performClick()
        compose.onNodeWithContentDescription("Office").performClick()
        icon(R.string.settings).performClick()
        assertEquals(1, settingsRequests)
        assertEquals(listOf(first.macAddress), opened)
        assertEquals(listOf(Triple(first, ConnectionState.CONNECTED, first.aacp.sessionId)), toggles)
    }

    @Test fun reconnectAtTheSameAddressUsesTheNewObjectAndLiveControls() {
        val original = device("Office", connection = ConnectionState.AVAILABLE)
        val replacement = device("Kitchen", slot = 0, state = AppleState(
            controlStates = mapOf(ControlCommandIdentifier.LISTENING_MODE to byteArrayOf(3))
        ))
        show(DesignSystem.Apple, original)
        row(R.string.nearby_tap_to_connect).assertIsDisplayed()
        compose.onNodeWithText("Office").performClick()
        compose.runOnIdle { rows.value = listOf(replacement) }
        compose.onNodeWithText("Office").assertDoesNotExist()
        icon(R.string.transparency).assertIsSelected()
        compose.onNodeWithContentDescription("Kitchen").performClick()
        assertEquals(listOf(
            Triple(original, ConnectionState.AVAILABLE, original.aacp.sessionId),
            Triple(replacement, ConnectionState.CONNECTED, replacement.aacp.sessionId)
        ), toggles)
    }

    @Test fun farOffScreenAccessoriesAreNotComposedUntilScrolledIntoView() {
        val devices = List(24) { device("Headphones $it", connection = ConnectionState.AVAILABLE) }
        show(DesignSystem.Material, *devices.toTypedArray())
        compose.onNodeWithText("Headphones 23").assertDoesNotExist()
        compose.onNode(hasScrollToIndexAction()).performScrollToIndex(23)
        compose.onNodeWithText("Headphones 23").assertIsDisplayed().performClick()
        assertEquals(devices.last(), toggles.single().first)
    }

    @Test
    @Config(qualifiers = "zh-rCN-w390dp-h844dp-xxhdpi")
    fun connectedAndAvailableRowsUseTheirOwnSettingsAndStatus() {
        val first = device("AirPods Pro 3", state = AppleState(
            battery = setOf(charge(BatteryComponent.LEFT, 86), charge(BatteryComponent.RIGHT, 82),
                charge(BatteryComponent.CASE, 56)),
            controlStates = mapOf(ControlCommandIdentifier.LISTENING_MODE to byteArrayOf(2))
        ))
        val other = device("AirPods Max", AirPodsModel.AIRPODS_MAX_USBC, ConnectionState.AVAILABLE)
        show(DesignSystem.Material, first, other)
        compose.onNodeWithText("AirPods Max").assertIsDisplayed()
        compose.onNodeWithContentDescription("充电盒, 56%", useUnmergedTree = true).assertIsDisplayed()
        snapshot("devices-zh-material")
        compose.onNodeWithText("AirPods Max").performClick()
        compose.onNodeWithText("AirPods Pro 3").performClick()
        assertEquals(listOf(first.macAddress), opened)
        assertEquals(other, toggles.single().first)
    }

    @Test fun enablingDebugRevealsTheLatestSourceEvenWhenThePercentageStayedTheSame() {
        val battery = charge(BatteryComponent.LEFT, 72).copy(timestamp = System.currentTimeMillis())
        val peer = device("Travel", state = AppleState(battery = setOf(battery)))
        fun source(text: String) = compose.onNodeWithText(text, substring = true, useUnmergedTree = true)
        fun change(origin: BatterySource) {
            val next = battery.copy(timestamp = System.currentTimeMillis(), source = origin)
            peer.loadInitialState(peer.state.value.copy(battery = setOf(next)), peer.settings.value, peer.metadata.value)
        }
        show(DesignSystem.Material, peer)
        compose.runOnIdle { change(BatterySource.BUDS_ADVERT) }
        source("BUDS_ADVERT").assertDoesNotExist()
        compose.runOnIdle { debug.value = true }
        source("BUDS_ADVERT").assertIsDisplayed()
        compose.runOnIdle { change(BatterySource.AACP) }
        source("AACP").assertIsDisplayed()
        source("BUDS_ADVERT").assertDoesNotExist()
        compose.runOnIdle { debug.value = false }
        source("AACP").assertDoesNotExist()
        compose.onNodeWithContentDescription("Left, 72%", useUnmergedTree = true).assertIsDisplayed()
    }

    @Test fun splitPaneReservesTheAppSettingsActionForTheSidePanel() {
        show(DesignSystem.Apple, device("Studio"), device("Travel", connection = ConnectionState.DISCONNECTED), split = true)
        icon(R.string.settings).assertDoesNotExist()
        row(R.string.devices).assertIsDisplayed()
        row(R.string.not_connected).assertIsDisplayed()
        snapshot("devices-apple")
    }

    @Test
    @Config(qualifiers = "w320dp-h740dp-xxhdpi")
    fun eachPercentageKeepsItsIconAndStatusAtDoubleTextSize() {
        val first = device("Earbuds", state = AppleState(battery = setOf(
            charge(BatteryComponent.LEFT, 0), charge(BatteryComponent.RIGHT, 99),
            charge(BatteryComponent.CASE, 100, BatteryStatus.CHARGING)
        )))
        show(DesignSystem.Apple, first, fontScale = 2f)
        for (part in listOf("Left, 0%", "Right, 99%", "Case, 100%, Charging")) {
            compose.onNodeWithContentDescription(part, useUnmergedTree = true).assertIsDisplayed()
        }
        snapshot("devices-large-font")
    }

    @Test @Config(qualifiers = "w280dp-h680dp-xhdpi")
    fun compactMaterial() = verifyCover(DesignSystem.Material)

    @Test @Config(qualifiers = "w280dp-h680dp-xhdpi")
    fun compactApple() = verifyCover(DesignSystem.Apple)

    private fun verifyCover(style: DesignSystem) {
        val name = "AirPods Pro 3"
        val peer = device(name, connection = ConnectionState.AVAILABLE, state = AppleState(battery = setOf(
            charge(BatteryComponent.LEFT, 100, BatteryStatus.CHARGING),
            charge(BatteryComponent.RIGHT, 0), charge(BatteryComponent.CASE, 88)
        )))
        show(style, peer, fontScale = 2f)
        snapshot("devices-cover-$style")
        fun layout(text: String): TextLayoutResult {
            val layouts = mutableListOf<TextLayoutResult>()
            compose.onNodeWithText(text, useUnmergedTree = true).assertIsDisplayed()
                .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
            return layouts.single()
        }
        for (value in listOf("100%", "0%", "88%")) {
            val reading = layout(value)
            // Intrinsic paragraph width includes rounding slack. Check the actual
            // percent sign against both edges of its measured text box.
            assertEquals(value.length, reading.getLineEnd(0, visibleEnd = true))
            assertFalse(reading.didOverflowHeight || reading.isLineEllipsized(0))
            val percent = reading.getBoundingBox(value.lastIndex)
            assertTrue("Clipped $value", percent.left >= 0f && percent.right <= reading.size.width)
        }
        val title = layout(name)
        assertTrue("Split the model name at ${title.getLineEnd(0)}", title.getLineEnd(0) >= 7)
        compose.onNodeWithContentDescription("Left, 100%, Charging", useUnmergedTree = true).assertIsDisplayed()
        fun tapIcon() = compose.onNodeWithContentDescription(name).assertWidthIsAtLeast(48.dp)
            .assertHeightIsAtLeast(48.dp).performTouchInput { click() }
        tapIcon()
        assertEquals(peer, toggles.single().first)
        compose.onNodeWithText(name).performClick()
        assertEquals(2, toggles.size)
        assertTrue(opened.isEmpty())

        val connected = device(name, slot = 0)
        compose.runOnIdle { rows.value = listOf(connected) }
        compose.onNodeWithText(name, useUnmergedTree = true).performTouchInput { click() }
        assertEquals(listOf(connected.macAddress), opened)
        assertEquals(2, toggles.size)
        tapIcon()
        assertEquals(Triple(connected, ConnectionState.CONNECTED, connected.aacp.sessionId), toggles.last())
        assertEquals(1, opened.size)
    }
}
