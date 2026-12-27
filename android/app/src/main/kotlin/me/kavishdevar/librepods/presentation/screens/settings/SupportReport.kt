package me.kavishdevar.librepods.presentation.screens.settings

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.SystemClock
import me.kavishdevar.librepods.BuildConfig
import me.kavishdevar.librepods.LibrePodsApplication
import me.kavishdevar.librepods.core.bluetooth.ble.BLEManager.ScanStatus
import me.kavishdevar.librepods.core.devices.AirPodsModel
import me.kavishdevar.librepods.core.devices.AppleDevice
import me.kavishdevar.librepods.core.devices.AppleMetadata
import me.kavishdevar.librepods.core.devices.ConnectionState
import me.kavishdevar.librepods.data.ConnectionHealthSnapshot
import me.kavishdevar.librepods.data.HealthBackgroundPolicy
import me.kavishdevar.librepods.data.HealthPlatformEvidence
import me.kavishdevar.librepods.data.HealthRowKind
import me.kavishdevar.librepods.data.HealthStatus
import me.kavishdevar.librepods.data.connectionHealthReport
import me.kavishdevar.librepods.presentation.readConnectionHealthPlatform
import me.kavishdevar.librepods.repository.LoadStatus

internal enum class SupportAdvice {
    PERMISSION, BLUETOOTH, STORAGE, START_SERVICE, LOADING, PAIR, SCAN_RETRY, SCAN_UNAVAILABLE,
    REPEATED, RECONNECT, WAITING, RESTRICTED, RECEIVING, UNKNOWN
}

/** Only fixed enums, booleans and the SDK level may cross the export boundary. No raw snapshots. */
internal data class SupportDevice(
    val model: AirPodsModel,
    val connection: ConnectionState,
    val rows: Map<HealthRowKind, HealthStatus>,
    val repeated: Set<HealthRowKind> = emptySet(),
)

internal data class SupportReport(
    val sdk: Int,
    val connect: Boolean?,
    val scan: Boolean,
    val enabled: Boolean?,
    val background: HealthBackgroundPolicy,
    val service: Boolean,
    val scanner: ScanStatus?,
    val storage: LoadStatus,
    val devices: List<SupportDevice>
) {
    val advice: SupportAdvice get() = when {
        connect == false || !scan -> SupportAdvice.PERMISSION
        enabled == false -> SupportAdvice.BLUETOOTH
        storage == LoadStatus.FAILED -> SupportAdvice.STORAGE
        storage == LoadStatus.LOADING -> SupportAdvice.LOADING
        !service -> SupportAdvice.START_SERVICE
        devices.isEmpty() -> SupportAdvice.PAIR
        scanner == ScanStatus.RETRYING -> SupportAdvice.SCAN_RETRY
        scanner == ScanStatus.UNAVAILABLE -> SupportAdvice.SCAN_UNAVAILABLE
        devices.any { it.repeated.isNotEmpty() } -> SupportAdvice.REPEATED
        devices.any { it.rows[HealthRowKind.CONTROL] == HealthStatus.WAITING_FOR_DATA } -> SupportAdvice.WAITING
        devices.all { it.connection == ConnectionState.DISCONNECTED || it.connection == ConnectionState.AVAILABLE } ->
            SupportAdvice.RECONNECT
        background == HealthBackgroundPolicy.RESTRICTED -> SupportAdvice.RESTRICTED
        devices.any { it.rows[HealthRowKind.CONTROL] == HealthStatus.RECEIVING_DATA } -> SupportAdvice.RECEIVING
        else -> SupportAdvice.UNKNOWN
    }

    fun text() = buildString {
        appendLine("LibrePods ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})")
        appendLine("variant=${BuildConfig.FLAVOR}-${BuildConfig.BUILD_TYPE}")
        appendLine("android.sdk=$sdk")
        appendLine("bluetooth.connect=${connect ?: "unknown"}")
        appendLine("bluetooth.scan=$scan")
        appendLine("bluetooth.enabled=${enabled ?: "unknown"}")
        appendLine("bluetooth.scanner=${scanner?.name ?: "UNKNOWN"}")
        appendLine("background=${background.name}")
        appendLine("service.active=$service")
        appendLine("storage=${storage.name}")
        appendLine("devices=${devices.size}")
        devices.forEachIndexed { index, device ->
            appendLine()
            appendLine("[device ${index + 1}]")
            appendLine("model=${device.model.name}")
            appendLine("connection=${device.connection.name}")
            for (kind in HealthRowKind.entries) {
                val key = kind.name.lowercase()
                appendLine("$key=${(device.rows[kind] ?: HealthStatus.UNKNOWN).name}")
                if (kind in device.repeated) appendLine("$key.repeated_reconnects=true")
            }
        }
    }.trimEnd()
}

internal fun supportDevice(
    metadata: AppleMetadata, connection: ConnectionState, address: String,
    health: ConnectionHealthSnapshot?, platform: HealthPlatformEvidence, now: Long
): SupportDevice {
    val report = connectionHealthReport(address, health, platform, now)
    return SupportDevice(metadata.model, connection, report.rows.associate { it.kind to it.status },
        report.rows.filter { it.repeatedReconnects }.mapTo(mutableSetOf()) { it.kind })
}

internal fun LibrePodsApplication.readSupportReport(): SupportReport {
    val platform = readConnectionHealthPlatform(this)
    val service = activeService.value
    val pairs = service?.devices?.value.orEmpty().values.filterIsInstance<AppleDevice>()
    val devices = pairs.map {
        val snapshot = it.aacp.healthSnapshot()
        supportDevice(it.metadata.value, it.connectionState.value, it.macAddress.value,
            snapshot, platform, SystemClock.elapsedRealtime())
    }
    val database = when {
        appDataRepository.saveFailed.value || service?.deviceReadFailed?.value == true ||
            service?.deviceWriteFailures?.value?.isNotEmpty() == true -> LoadStatus.FAILED
        service?.loadingDevices?.value == true -> LoadStatus.LOADING
        else -> appDataRepository.status.value
    }
    return SupportReport(
        Build.VERSION.SDK_INT, platform.bluetoothPermission,
        checkSelfPermission(Manifest.permission.BLUETOOTH_SCAN) == PackageManager.PERMISSION_GRANTED,
        platform.bluetoothEnabled,
        connectionHealthReport(null, null, platform, SystemClock.elapsedRealtime()).backgroundPolicy,
        service != null, service?.scanStatus(), database, devices
    )
}
