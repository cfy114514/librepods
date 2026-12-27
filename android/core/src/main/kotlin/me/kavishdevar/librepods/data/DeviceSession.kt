package me.kavishdevar.librepods.data

import android.os.SystemClock
import kotlinx.coroutines.*
import me.kavishdevar.librepods.core.bluetooth.aacp.types.ControlCommandIdentifier
import me.kavishdevar.librepods.core.devices.AppleDevice
import me.kavishdevar.librepods.core.devices.AirPodsModel
import me.kavishdevar.librepods.core.devices.AirPodsSpecs
import me.kavishdevar.librepods.core.devices.Battery as DeviceBattery
import me.kavishdevar.librepods.core.devices.BatteryComponent as Component
import me.kavishdevar.librepods.core.devices.BatteryStatus as DeviceStatus

internal fun Component.sessionComponent(): Int = when (this) {
    Component.LEFT -> BatteryComponent.LEFT
    Component.RIGHT -> BatteryComponent.RIGHT
    Component.CASE -> BatteryComponent.CASE
    Component.HEADSET -> BatteryComponent.HEADSET
}

internal fun Set<DeviceBattery>.sessionBatteries(): List<Battery> = map { reading ->
    val status = when (reading.status) {
        DeviceStatus.CHARGING -> BatteryStatus.CHARGING
        DeviceStatus.NOT_CHARGING -> BatteryStatus.NOT_CHARGING
        DeviceStatus.DISCONNECTED -> BatteryStatus.DISCONNECTED
        DeviceStatus.OPTIMIZED_CHARGING -> BatteryStatus.OPTIMIZED_CHARGING
        DeviceStatus.UNKNOWN -> 0
    }
    Battery(reading.component.sessionComponent(), reading.level, status)
}

/** The model takes precedence over unrelated cached parts. A lone live report can arrive first. */
internal fun deviceBatteryReadings(
    model: AirPodsModel, peer: String, live: Set<DeviceBattery>, history: BatteryHistorySnapshot,
    showHistory: Boolean, now: Long, days: Int
): List<DisplayBattery> {
    val headset = when {
        model != AirPodsModel.UNKNOWN -> AirPodsSpecs.getSpec(model).isHeadset
        live.isNotEmpty() -> live.any { it.component == Component.HEADSET }
        else -> showHistory && history.readings.keys.singleOrNull() == BatteryComponent.HEADSET &&
            history.address == batteryHistoryIdentity(peer)
    }
    return displayBatteries(
        peer, live.sessionBatteries(), live.isNotEmpty(), history, showHistory, now,
        days.coerceIn(1, 30) * 86_400_000L, headset
    )
}

/** One owner per device, independent of the currently visible settings screen. */
internal class DeviceSession(private val device: AppleDevice) {
    private val history = BatteryHistoryStore(device.context, device.macAddress.value)
    fun closeHistory() = history.close()
    fun historicalReadings(days: Int): List<DisplayBattery> = deviceBatteryReadings(
        device.metadata.value.model, device.macAddress.value, emptySet(), history.snapshot(),
        true, System.currentTimeMillis(), days
    )

    private val repository = BatterySessionRepository(SystemClock::elapsedRealtime)
    private val lease = repository.claim()
    private var battery: BatterySessionRepository.Connection? = null
    val snapshots = repository.snapshots
    private val controller = ScenePresetController()
    val results = controller.state
    private var context: SceneContext? = null
    private var generation = 0L
    private var sequence = 0L
    private var scope: CoroutineScope? = null

    @Synchronized fun open() {
        close()
        val peer = device.macAddress.value
        battery = lease.connect(peer, device.metadata.value.model)
        context = SceneContext(peer, 0, 0, ++generation)
        controller.setContext(context)
        scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    }

    @Synchronized fun close() {
        scope?.cancel()
        scope = null
        controller.setContext(null)
        context = null
        if (battery != null) history.flush()
        battery?.close()
        battery = null
    }

    fun widgetReadings(): List<DisplayBattery> {
        val settings = device.settings.value
        val active = device.connectionState.value
        val readings = device.state.value.battery.filterTo(mutableSetOf()) {
            active == me.kavishdevar.librepods.core.devices.ConnectionState.CONNECTED ||
                (active == me.kavishdevar.librepods.core.devices.ConnectionState.AVAILABLE &&
                    it.source != me.kavishdevar.librepods.core.devices.BatterySource.AACP)
        }
        return deviceBatteryReadings(
            device.metadata.value.model, device.macAddress.value, readings, history.snapshot(),
            settings.showBatteryHistory, System.currentTimeMillis(), settings.batteryHistoryDays
        )
    }

    val historyUpdates get() = history.snapshots

    // Nearby reports can fill the display cache. They never start a session
    // or count as samples for discharge estimates.
    fun recordNearby(readings: Set<DeviceBattery>) {
        if (readings.isEmpty() || AirPodsSpecs.getSpec(device.metadata.value.model).isHeadset) return
        val accepted = device.state.value.battery
        val visible = if (accepted.containsAll(readings)) readings else readings.intersect(accepted)
        if (visible.isNotEmpty()) history.recordNearby(device.macAddress.value, visible)
    }

    fun record(readings: Set<DeviceBattery>, complete: Boolean) {
        val now = SystemClock.elapsedRealtime()
        val values = readings.sessionBatteries()
        if (complete) battery?.recordReceived(values, now)
        if (values.isNotEmpty()) history.record(device.macAddress.value, values)
    }

    @Synchronized fun report(id: ControlCommandIdentifier, value: Byte) {
        val setting = SceneSetting.entries.find { it.identifier == id } ?: return
        controller.received(context ?: return, setting, value.toInt(), ++sequence)
    }

    fun supersede(id: ControlCommandIdentifier) {
        SceneSetting.entries.find { it.identifier == id }?.let { controller.supersede(it) }
    }

    @Synchronized fun apply(id: ScenePresetId, premium: () -> Boolean, send: (ControlCommandIdentifier, Int) -> Boolean) {
        val owner = context ?: return
        val worker = scope ?: return
        if (results.value.isApplying) return
        fun capabilities() = AirPodsSpecs.getSpec(device.metadata.value.model).baseCapabilities
        val plan = scenePresetPlans(capabilities(), premium()).find { it.id == id } ?: return
        val commands = controller.begin(owner, plan)
        val attempt = commands.firstOrNull()?.attempt ?: return
        worker.launch {
            delay(8000)
            controller.expire(attempt)
        }
        worker.launch {
            for (command in commands) {
                synchronized(this@DeviceSession) {
                    if (!controller.isCurrent(command)) return@synchronized
                    if (!sceneSettingSupported(command.target, capabilities(), premium())) {
                        controller.rejected(command)
                        return@synchronized
                    }
                    controller.writeStarted(command, sequence)
                }
                if (!controller.isCurrent(command)) continue
                val accepted = send(command.target.setting.identifier, command.target.value)
                controller.writeFinished(command, accepted)
                controller.dispatchCompleted(command)
            }
        }
    }
}
