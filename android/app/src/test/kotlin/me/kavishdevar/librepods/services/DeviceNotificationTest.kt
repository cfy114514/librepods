package me.kavishdevar.librepods.services

import android.app.Application
import android.app.Notification
import android.app.NotificationManager
import android.content.Intent
import java.io.File
import kotlin.time.Instant
import kotlin.uuid.Uuid
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import me.kavishdevar.librepods.R
import me.kavishdevar.librepods.core.bluetooth.MacAddress
import me.kavishdevar.librepods.core.bluetooth.aacp.types.ControlCommandIdentifier.ALLOW_OFF_OPTION
import me.kavishdevar.librepods.core.bluetooth.aacp.types.ControlCommandIdentifier.LISTENING_MODE
import me.kavishdevar.librepods.core.data.recording.Recording
import me.kavishdevar.librepods.core.data.recording.RecordingState
import me.kavishdevar.librepods.core.devices.AirPodsModel
import me.kavishdevar.librepods.core.devices.AppleDevice
import me.kavishdevar.librepods.core.devices.AppleState
import me.kavishdevar.librepods.core.devices.BatteryComponent
import me.kavishdevar.librepods.core.devices.BatterySource
import me.kavishdevar.librepods.core.devices.BatteryStatus
import me.kavishdevar.librepods.core.devices.ConnectionState
import me.kavishdevar.librepods.data.app.LibrePodsIntents
import me.kavishdevar.librepods.data.app.LibrePodsIntents.Extras
import me.kavishdevar.librepods.presentation.AccessoryScreenTest
import me.kavishdevar.librepods.presentation.screens.apple.ControlsTestRunner
import me.kavishdevar.librepods.presentation.widgets.listeningLabel
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(ControlsTestRunner::class)
@Config(sdk = [33, 37], application = Application::class)
class DeviceNotificationTest : AccessoryScreenTest() {
    private fun report(mode: Int?, allowOff: Boolean = true) = AppleState(
        controlStates = buildMap {
            if (mode != null) put(LISTENING_MODE, byteArrayOf(mode.toByte()))
            if (allowOff) put(ALLOW_OFF_OPTION, byteArrayOf(1))
        },
        battery = setOf(charge(BatteryComponent.LEFT, 84), charge(BatteryComponent.RIGHT, 79))
    )

    private fun AppleDevice.show(state: AppleState): Notification {
        loadInitialState(state, settings.value, metadata.value)
        return context.deviceNotification(requireNotNull(notice()))
    }

    @Test fun allOtherListeningModesFitTheThreeSystemActionSlots() {
        val peer = device("Travel")
        for (mode in listOf(null, 1, 2, 3, 4)) {
            val notification = peer.show(report(mode))
            val actual = notification.actions.map {
                assertTrue(it.actionIntent.isImmutable)
                val intent = shadowOf(it.actionIntent).savedIntent
                assertEquals(LibrePodsIntents.ACTION_SET_ANC_MODE, intent.action)
                assertEquals(peer.aacp.sessionId, intent.getLongExtra(Extras.SESSION, -1L))
                assertEquals(peer.macAddress.value, intent.getStringExtra(Extras.MAC_ADDRESS))
                val number = intent.getIntExtra(Extras.ANC_MODE, -1)
                assertEquals(peer.context.getString(listeningLabel(number)), it.title.toString())
                number
            }
            assertEquals(listOf(1, 3, 4, 2) - (mode ?: 1), actual)
            if (mode != null) {
                assertEquals(peer.context.getString(listeningLabel(mode)),
                    notification.extras.getCharSequence(Notification.EXTRA_SUB_TEXT)?.toString())
            } else assertNull(notification.extras.getCharSequence(Notification.EXTRA_SUB_TEXT))
        }
    }

    @Test fun theConnectButtonIdentifiesTheSessionThatOfferedIt() {
        val peer = device("Nearby", connection = ConnectionState.AVAILABLE)
        val operation = peer.show(report(2)).actions.single().actionIntent
        val intent = shadowOf(operation).savedIntent
        assertTrue(operation.isImmutable)
        assertEquals(LibrePodsIntents.ACTION_CONNECT, intent.action)
        assertEquals(peer.macAddress.value, intent.getStringExtra(Extras.MAC_ADDRESS))
        assertEquals(peer.aacp.sessionId, intent.getLongExtra(Extras.SESSION, -1L))
    }

    @Test fun earlierModelsDoNotOfferUnsupportedModesOrComponents() {
        val pro = device("Travel", AirPodsModel.AIRPODS_PRO_1, state = report(4))
        assertEquals(listOf(1, 3, 2), pro.notice()?.actions)
        assertNull(pro.notice()?.current)
        val buds = device("Home", AirPodsModel.AIRPODS_3, state = report(2))
        assertTrue(buds.notice()!!.actions.isEmpty())
        assertNull(buds.notice()?.current)
        val headset = device("Max", AirPodsModel.AIRPODS_MAX_LIGHTNING, state = report(2).copy(
            battery = report(2).battery + charge(BatteryComponent.HEADSET, 91)
        ))
        assertEquals(mapOf(BatteryComponent.HEADSET to 91), headset.notice()?.levels)
        assertEquals(listOf(1, 3, 2), headset.notice()?.actions)
    }

    @Test fun nearbyOnlyShowsAdvertisedBatteriesAndRejectsAConnectionChange() {
        val state = report(3).copy(battery = report(3).battery +
            charge(BatteryComponent.CASE, 66).copy(source = BatterySource.CASE_ADVERT))
        val available = device("Nearby", connection = ConnectionState.AVAILABLE, state = state)
        val notice = requireNotNull(available.notice())
        assertEquals(mapOf(BatteryComponent.CASE to 66), notice.levels)
        assertTrue(notice.stillTargets(available))
        assertFalse(notice.copy(nearby = false).stillTargets(available))
        assertFalse(notice.copy(session = notice.session - 1).stillTargets(available))
        assertFalse(notice.stillTargets(device("Other", connection = ConnectionState.AVAILABLE)))
        available.linkLost()
        assertFalse(notice.stillTargets(available))
        assertNull(available.notice())
    }

    @Test fun tappingAnOldNoticeCannotReconnectAReplacementOrOverrideACall() {
        val first = device("Nearby", connection = ConnectionState.AVAILABLE, slot = 4)
        val second = device("Again", connection = ConnectionState.AVAILABLE, slot = 4)
        val request = shadowOf(first.show(report(2)).actions.single().actionIntent).savedIntent
        var current: AppleDevice? = first
        val calls = PhoneCallWindow()
        fun admission(intent: Intent = request): (() -> Boolean)? {
            var guard: (() -> Boolean)? = null
            intent.connectFromNotice(
                find = { address -> current?.takeIf { it.macAddress == address } },
                allowed = { !calls.blocks(7L) },
                connect = { pair, valid ->
                    assertSame(first, pair)
                    guard = valid
                }
            )
            return guard
        }
        val admitted = checkNotNull(admission())
        assertTrue(admitted())
        assertNull(admission(Intent(request).apply { removeExtra(Extras.SESSION) }))
        assertNull(admission(Intent(request).putExtra(Extras.MAC_ADDRESS, "invalid")))
        current = second
        assertFalse(admitted())
        assertNull(admission())
        current = first
        calls.audioMode(true, 8L)
        assertFalse(admitted())
        assertNull(admission())
        calls.audioMode(false, 9L)
        assertFalse(admitted())
        first.linkLost()
        assertNull(admission())
    }

    @Test fun theSameAddressSuffixDoesNotHideOrClearTheOtherPair() {
        val peer = device("Studio")
        val first = requireNotNull(peer.notice())
        val second = first.copy(address = MacAddress("04:00:00:00:00:00"), name = "Office")
        assertEquals(first.address.toNotificationId(), second.address.toNotificationId())
        val notifications = peer.context.getSystemService(NotificationManager::class.java)
        notifications.showDeviceNotice(first.address, peer.context.deviceNotification(first))
        notifications.showDeviceNotice(second.address, peer.context.deviceNotification(second))
        assertEquals(2, notifications.activeNotifications.size)
        notifications.showDeviceNotice(first.address, null)
        assertEquals("Office", notifications.activeNotifications.single().notification.extras
            .getCharSequence(Notification.EXTRA_TITLE).toString())
        notifications.showDeviceNotice(second.address, null)
    }

    @Test @Config(qualifiers = "zh-rCN")
    fun aLocalizedBatteryLineShowsLiveZeroesAndNoDisconnectedPlaceholder() {
        val peer = device("Studio")
        val notice = peer.show(report(1, allowOff = false).copy(battery = setOf(
            charge(BatteryComponent.RIGHT, 42), charge(BatteryComponent.LEFT, 0),
            charge(BatteryComponent.CASE, 98, BatteryStatus.DISCONNECTED)
        )))
        val line = notice.extras.getCharSequence(Notification.EXTRA_TEXT).toString()
        val left = peer.context.getString(R.string.left)
        val right = peer.context.getString(R.string.right)
        assertEquals("$left 0% · $right 42%", line)
        assertEquals(peer.context.getString(R.string.off), notice.extras.getCharSequence(Notification.EXTRA_SUB_TEXT))
        assertEquals(listOf(3, 4, 2), notice.actions.map {
            shadowOf(it.actionIntent).savedIntent.getIntExtra(Extras.ANC_MODE, -1)
        })
    }

    @Test fun repeatedBatteryTimesDoNotRepostOrHideRealChanges() = runBlocking {
        val peer = device("Desk", state = report(2))
        val shown = mutableListOf<DeviceNotice?>()
        val watcher = launch(Dispatchers.Unconfined) { peer.displayChanges(AppleDevice::notice).collect { shown.add(it) } }
        try {
            val start = peer.state.value
            repeat(1_000) { i ->
                peer.loadInitialState(
                    start.copy(battery = start.battery.map { it.copy(timestamp = i.toLong()) }.toSet()),
                    peer.settings.value, peer.metadata.value
                )
            }
            assertEquals(listOf(2), shown.map { it?.current })
            peer.loadInitialState(report(3), peer.settings.value, peer.metadata.value)
            peer.loadInitialState(report(3), peer.settings.value, peer.metadata.value.copy(name = "Office"))
            assertEquals(listOf("Desk", "Desk", "Office"), shown.map { it?.name })
            peer.linkLost()
            assertNull(shown.last())
        } finally {
            watcher.cancel()
        }
    }

    @Test fun recordingKeepsItsTimerAndOnlyOffersStopOnThisTake() {
        val peer = device("Studio")
        val take = Recording(Uuid.random(), File("voice.wav"), Instant.fromEpochMilliseconds(3_000L))
        val notice = peer.show(report(4).copy(recordingState = RecordingState(true, take)))
        assertEquals(3_000L, notice.`when`)
        assertTrue(notice.extras.getBoolean(Notification.EXTRA_SHOW_CHRONOMETER))
        assertNull(notice.extras.getCharSequence(Notification.EXTRA_SUB_TEXT))
        val stop = notice.actions.single()
        assertEquals(peer.context.getString(R.string.recorder_stop), stop.title.toString())
        val request = shadowOf(stop.actionIntent).savedIntent
        assertEquals(LibrePodsIntents.ACTION_STOP_RECORDING, request.action)
        assertEquals(peer.aacp.sessionId, request.getLongExtra(Extras.SESSION, -1L))
        assertEquals(take.uuid.toString(), request.getStringExtra(Extras.RECORDING))
    }
}
