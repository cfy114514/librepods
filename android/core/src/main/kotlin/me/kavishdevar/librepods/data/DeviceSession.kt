package me.kavishdevar.librepods.data

import android.os.SystemClock
import kotlinx.coroutines.*
import me.kavishdevar.librepods.core.bluetooth.aacp.types.ControlCommandIdentifier
import me.kavishdevar.librepods.core.devices.AppleDevice
import me.kavishdevar.librepods.core.devices.AirPodsModel
import me.kavishdevar.librepods.core.devices.DeviceComponent
import me.kavishdevar.librepods.core.devices.isUsable
import me.kavishdevar.librepods.core.devices.AirPodsSpecs
import me.kavishdevar.librepods.core.devices.Battery as DeviceBattery
import me.kavishdevar.librepods.core.devices.BatteryComponent as Component
import me.kavishdevar.librepods.core.devices.BatteryStatus as DeviceStatus

/** A missing reading must not turn a known headset into two earbuds and a case. */
internal fun headsetWidgetReading(model: AirPodsModel, readings: Set<DeviceBattery>): DisplayBattery? {
    val headset = readings.singleOrNull { it.component == Component.HEADSET && it.isUsable() }
    if (headset != null) {
        return DisplayBattery(DisplayBattery.HEADSET, headset.level, headset.status != DeviceStatus.NOT_CHARGING)
    }
    val component = AirPodsSpecs.getSpec(model).components.singleOrNull()?.type
    return if (component == DeviceComponent.HEADSET) DisplayBattery(DisplayBattery.HEADSET) else null
}

/** One owner per device, independent of the currently visible settings screen. */
internal class DeviceSession(private val device: AppleDevice) {
    private val history = BatteryHistoryStore(device.context, device.macAddress.value)
    fun closeHistory() = history.close()
    fun historicalReadings(days: Int): List<DisplayBattery> = displayBatteries(
        device.macAddress.value, emptyList(), false, history.snapshot(), true,
        System.currentTimeMillis(), days.coerceIn(1, 30) * 86_400_000L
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
        battery = lease.connect(peer)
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

    private fun convert(readings: Set<DeviceBattery>): List<Battery> =
        readings.mapNotNull {
            val side = when (it.component) {
                Component.LEFT -> BatteryComponent.LEFT
                Component.RIGHT -> BatteryComponent.RIGHT
                Component.CASE -> BatteryComponent.CASE
                else -> return@mapNotNull null
            }
            val status = when (it.status) {
                DeviceStatus.CHARGING -> BatteryStatus.CHARGING
                DeviceStatus.NOT_CHARGING -> BatteryStatus.NOT_CHARGING
                DeviceStatus.DISCONNECTED -> BatteryStatus.DISCONNECTED
                DeviceStatus.OPTIMIZED_CHARGING -> BatteryStatus.OPTIMIZED_CHARGING
                else -> 0
            }
            Battery(side, it.level, status)
        }

    fun widgetReadings(): List<DisplayBattery> {
        val settings = device.settings.value
        val active = device.connectionState.value
        val readings = device.state.value.battery.filterTo(mutableSetOf()) {
            active == me.kavishdevar.librepods.core.devices.ConnectionState.CONNECTED ||
                (active == me.kavishdevar.librepods.core.devices.ConnectionState.AVAILABLE &&
                    it.source != me.kavishdevar.librepods.core.devices.BatterySource.AACP)
        }
        // Headsets have a single component and no left/right history slots.
        headsetWidgetReading(device.metadata.value.model, readings)?.let { return listOf(it) }
        return displayBatteries(device.macAddress.value, convert(readings), true, history.snapshot(),
            settings.showBatteryHistory, System.currentTimeMillis(), settings.batteryHistoryDays.coerceIn(1, 30) * 86_400_000L)
    }

    val historyUpdates get() = history.snapshots

    fun record(readings: Set<DeviceBattery>, complete: Boolean) {
        val now = SystemClock.elapsedRealtime()
        val values = convert(readings)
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
