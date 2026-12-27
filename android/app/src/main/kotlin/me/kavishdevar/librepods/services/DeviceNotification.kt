package me.kavishdevar.librepods.services

import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import java.text.NumberFormat
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import me.kavishdevar.librepods.R
import me.kavishdevar.librepods.core.bluetooth.MacAddress
import me.kavishdevar.librepods.core.data.recording.Recording
import me.kavishdevar.librepods.core.devices.AirPodsSpecs
import me.kavishdevar.librepods.core.devices.AppleDevice
import me.kavishdevar.librepods.core.devices.BatteryComponent
import me.kavishdevar.librepods.core.devices.BatterySource
import me.kavishdevar.librepods.core.devices.ConnectionState
import me.kavishdevar.librepods.core.devices.isUsable
import me.kavishdevar.librepods.data.app.LibrePodsIntents
import me.kavishdevar.librepods.data.hasActiveCall
import me.kavishdevar.librepods.data.listeningTarget
import me.kavishdevar.librepods.presentation.activities.MainActivity
import me.kavishdevar.librepods.presentation.widgets.listeningIcon
import me.kavishdevar.librepods.presentation.widgets.listeningLabel

/** Only the fields that can change the visible notification or its actions. */
internal data class DeviceNotice(
    val address: MacAddress,
    val session: Long,
    val name: String,
    val nearby: Boolean,
    val levels: Map<BatteryComponent, Int> = emptyMap(),
    val current: Int? = null,
    val actions: List<Int> = emptyList(),
    val recording: Recording? = null
) {
    fun stillTargets(device: AppleDevice) = address == device.macAddress && session == device.aacp.sessionId &&
        device.connectionState.value == (if (nearby) ConnectionState.AVAILABLE else ConnectionState.CONNECTED)
}

internal fun AppleDevice.notice(): DeviceNotice? {
    val session = aacp.sessionId
    val nearby = when (connectionState.value) {
        ConnectionState.AVAILABLE -> true
        ConnectionState.CONNECTED -> false
        else -> return null
    }
    val report = state.value
    val info = metadata.value
    val base = DeviceNotice(macAddress, session, info.name, nearby)
    if (!nearby && report.recordingState.isRecording) {
        report.recordingState.recording?.let { return base.copy(recording = it) }
    }
    val spec = AirPodsSpecs.getSpec(info.model)
    val levels = report.battery.filter {
        it.isUsable() && !(nearby && it.source == BatterySource.AACP) && when (it.component) {
            BatteryComponent.HEADSET -> !spec.hasSeparateEarbuds
            else -> !spec.isHeadset
        }
    }.associate { it.component to it.level }
    if (nearby) return base.copy(levels = levels)
    val target = listeningTarget(macAddress, session, info, report)
    // Standard Android notifications only have three visible action slots.
    // Until the first report, keep noise cancellation accessible in preference to Off.
    val actions = if (target.modes.size > 3) target.modes - (target.current ?: 1) else target.modes
    return base.copy(levels = levels, current = target.current, actions = actions)
}

// StateFlow can conflate an entire reconnect. Observe the session even when every
// displayed value returns to its previous value before the collector can resume.
internal fun <T> AppleDevice.displayChanges(read: AppleDevice.() -> T) =
    combine(state, metadata, connectionState, aacp.sessions) { _, _, _, _ -> read() }.distinctUntilChanged()

// Numeric notification ids only include the last four address bytes.
internal fun NotificationManager.showDeviceNotice(address: MacAddress, notification: Notification?) {
    val tag = "device_$address"
    val id = address.toNotificationId()
    if (notification == null) cancel(tag, id) else notify(tag, id, notification)
}

private fun Context.batteryText(levels: Map<BatteryComponent, Int>): String {
    if (levels.isEmpty()) return getString(R.string.battery_not_available)
    val format = NumberFormat.getPercentInstance(resources.configuration.locales[0])
    return BatteryComponent.entries.mapNotNull { component ->
        val level = levels[component] ?: return@mapNotNull null
        val label = when (component) {
            BatteryComponent.LEFT -> R.string.left
            BatteryComponent.RIGHT -> R.string.right
            BatteryComponent.CASE -> R.string.case_alt
            BatteryComponent.HEADSET -> R.string.headphones
        }
        "${getString(label)} ${format.format(level / 100.0)}"
    }.joinToString(" · ")
}

internal fun Context.deviceNotification(notice: DeviceNotice): Notification {
    val address = notice.address
    val session = notice.session
    val builder = NotificationCompat.Builder(this, "device_$address")
        .setSmallIcon(R.drawable.ic_airpods)
        .setContentTitle(notice.name)
        .setContentIntent(PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE
        ))
        .setCategory(Notification.CATEGORY_STATUS)
        .setPriority(NotificationCompat.PRIORITY_LOW)
        .setOnlyAlertOnce(true)
        .setShowWhen(false)
        .setOngoing(true)

    fun addButton(icon: Int, label: Int, operation: String, mode: Int? = null) {
        val request = Intent(this, LibrePodsService::class.java).apply {
            action = operation
            identifier = "notification/${address.value}/$session/${notice.recording?.uuid ?: mode ?: 0}"
            putExtra(LibrePodsIntents.Extras.MAC_ADDRESS, address.value)
            putExtra(LibrePodsIntents.Extras.SESSION, session)
            if (mode != null) putExtra(LibrePodsIntents.Extras.ANC_MODE, mode)
            notice.recording?.let { putExtra(LibrePodsIntents.Extras.RECORDING, it.uuid.toString()) }
        }
        builder.addAction(icon, getString(label), PendingIntent.getService(
            this, address.toNotificationId(), request, PendingIntent.FLAG_IMMUTABLE
        ))
    }

    val take = notice.recording
    if (take != null) {
        builder.setContentText(getString(R.string.recorder_active))
            .setWhen(take.createdAt.toEpochMilliseconds()).setShowWhen(true).setUsesChronometer(true)
        addButton(R.drawable.ic_power, R.string.recorder_stop, LibrePodsIntents.ACTION_STOP_RECORDING)
    } else {
        val text = batteryText(notice.levels)
        builder.setContentText(text).setStyle(NotificationCompat.BigTextStyle().bigText(text))
        if (notice.nearby) {
            builder.setSubText(getString(R.string.available))
            addButton(R.drawable.ic_power, R.string.connect, LibrePodsIntents.ACTION_CONNECT)
        } else {
            notice.current?.let { builder.setSubText(getString(listeningLabel(it))) }
            for (mode in notice.actions) {
                addButton(listeningIcon(mode), listeningLabel(mode), LibrePodsIntents.ACTION_SET_ANC_MODE, mode)
            }
        }
    }
    return builder.build()
}

/** Keep the same guard through the asynchronous bond and profile checks. */
internal fun Intent.connectFromNotice(
    find: (MacAddress) -> AppleDevice?,
    allowed: () -> Boolean,
    connect: (AppleDevice, () -> Boolean) -> Unit
) {
    if (action != LibrePodsIntents.ACTION_CONNECT) return
    val address = getStringExtra(LibrePodsIntents.Extras.MAC_ADDRESS)
        ?.let { runCatching { MacAddress(it) }.getOrNull() } ?: return
    val session = getLongExtra(LibrePodsIntents.Extras.SESSION, -1L)
    val pair = find(address) ?: return
    fun current() = allowed() && find(address) === pair && pair.aacp.sessionId == session &&
        pair.connectionState.value == ConnectionState.AVAILABLE && !pair.state.value.hasActiveCall()
    if (current()) connect(pair, ::current)
}
