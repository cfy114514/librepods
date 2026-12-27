package me.kavishdevar.librepods.presentation.components

import androidx.compose.runtime.mutableLongStateOf
import android.os.SystemClock
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import me.kavishdevar.librepods.R
import me.kavishdevar.librepods.core.bluetooth.aacp.ControlUpdateStatus
import me.kavishdevar.librepods.data.ConnectionHealthReport
import me.kavishdevar.librepods.data.ConnectionHealthRow
import me.kavishdevar.librepods.data.ConnectionHealthSnapshot
import me.kavishdevar.librepods.data.HealthBackgroundPolicy
import me.kavishdevar.librepods.data.HealthProfileState
import me.kavishdevar.librepods.data.HealthRowKind
import me.kavishdevar.librepods.data.HealthStatus
import me.kavishdevar.librepods.data.connectionHealthReport
import me.kavishdevar.librepods.presentation.ConnectionHealthAction
import me.kavishdevar.librepods.presentation.ConnectionHealthObserver
import me.kavishdevar.librepods.presentation.openConnectionHealthSettings
import me.kavishdevar.librepods.presentation.performConnectionHealthAction
import me.kavishdevar.librepods.presentation.readConnectionHealthPlatform
import me.kavishdevar.librepods.utils.readMediaOutput

/** Attach only where visible. Disposing the card stops all observation, including queued refreshes. */
@Composable
fun ObservedConnectionHealthCard(
    selectedPeer: String?,
    selectionVersion: Long,
    serviceBindingId: Long,
    readService: () -> ConnectionHealthSnapshot?,
    modifier: Modifier = Modifier,
    onOpenDiagnostics: (() -> Unit)? = null,
    controlUpdate: ControlUpdateStatus? = null,
    controlRecovery: (@Composable () -> Unit)? = null,
    onRequestControls: (() -> Unit)? = null,
) {
    val context = LocalContext.current.applicationContext
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val preview = LocalInspectionMode.current
    val observer = remember(selectedPeer, selectionVersion, serviceBindingId, lifecycle) { ConnectionHealthObserver(selectedPeer) }
    val empty = remember(observer) { connectionHealthReport(selectedPeer, null, null, SystemClock.elapsedRealtime()) }
    var report by remember(observer) { mutableStateOf(empty) }
    val refreshing by observer.reading.collectAsState()
    var failedAction by remember(observer) { mutableStateOf(false) }
    var lastRefresh by remember(observer) { mutableLongStateOf(-1_000L) }

    val refresh = observeSamples(observer, lifecycle, 5_000L, enabled = !preview, onStop = { report = empty }, read = {
        val platform = readConnectionHealthPlatform(context)
        runCatching { readService() }.getOrNull() to platform
    }) { clock ->
        observer.reports(clock, SystemClock::elapsedRealtime).collect { report = it }
    }
    LaunchedEffect(observer, controlUpdate) {
        if (controlUpdate == ControlUpdateStatus.RECEIVED && lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) {
            refresh()
        }
    }
    ConnectionHealthCard(report, refreshing,
        onRefresh = {
            val now = SystemClock.elapsedRealtime()
            if (now - lastRefresh >= 1_000 && lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) {
                lastRefresh = now
                refresh()
            }
        },
        onAction = { action ->
            failedAction = !performConnectionHealthAction(action,
                openSettings = { openConnectionHealthSettings(context, it) }, openDiagnostics = onOpenDiagnostics)
        },
        diagnosticsAvailable = onOpenDiagnostics != null,
        actionFailed = failedAction,
        mediaOutput = { peer ->
            key(observer) {
                MediaOutputCheck(peer) { selected -> withContext(Dispatchers.IO) { readMediaOutput(context, selected) } }
            }
        },
        controlUpdate = controlUpdate,
        controlRecovery = controlRecovery,
        onRequestControls = onRequestControls,
        modifier = modifier)
}

@Composable
fun ConnectionHealthCard(
    report: ConnectionHealthReport,
    refreshing: Boolean,
    onRefresh: () -> Unit,
    onAction: (ConnectionHealthAction) -> Unit,
    modifier: Modifier = Modifier,
    diagnosticsAvailable: Boolean = false,
    actionFailed: Boolean = false,
    controlUpdate: ControlUpdateStatus? = null,
    mediaOutput: (@Composable (String) -> Unit)? = null,
    controlRecovery: (@Composable () -> Unit)? = null,
    onRequestControls: (() -> Unit)? = null,
) {
    val shape = MaterialTheme.shapes.extraLarge
    Surface(modifier.fillMaxWidth(), shape = shape, color = MaterialTheme.colorScheme.surface) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(stringResource(R.string.connection_health_title), style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.semantics { heading() })
            Text(stringResource(R.string.connection_health_scope), style = MaterialTheme.typography.bodySmall)
            report.rows.forEachIndexed { index, observed ->
                val liveControl = observed.kind == HealthRowKind.CONTROL && !report.permissionRequired &&
                    (observed.status == HealthStatus.WAITING_FOR_DATA || observed.status == HealthStatus.RECEIVING_DATA ||
                        observed.status == HealthStatus.STALE)
                // The status snapshot may be up to one polling interval older than a direct reply.
                val row = if (liveControl && controlUpdate == ControlUpdateStatus.RECEIVED)
                    observed.copy(status = HealthStatus.RECEIVING_DATA) else observed
                val peer = report.peer
                val showOutput = row.kind == HealthRowKind.MEDIA && mediaOutput != null && peer != null &&
                    report.checkedAt != null && !report.permissionRequired && row.status != HealthStatus.NO_DEVICE &&
                    row.status != HealthStatus.PERMISSION_REQUIRED && row.status != HealthStatus.BLUETOOTH_OFF
                if (index > 0) HorizontalDivider()
                Column(
                    Modifier.semantics(mergeDescendants = true) {},
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(stringResource(healthTitle(row.kind)), modifier = Modifier.padding(end = 12.dp),
                            style = MaterialTheme.typography.titleSmall)
                        Text(stringResource(healthStatus(row.status)), style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary)
                    }
                    if (!showOutput || row.status != HealthStatus.CONNECTED) {
                        Text(stringResource(healthDetail(row)), style = MaterialTheme.typography.bodySmall)
                    }
                    if (row.repeatedReconnects) {
                        Text(stringResource(R.string.connection_health_repeated),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.tertiary)
                    }
                    val lastState = row.lastProfileState
                    if (row.status == HealthStatus.STALE && lastState != null) {
                        Text(stringResource(R.string.connection_health_last_profile,
                            stringResource(healthProfileState(lastState))), style = MaterialTheme.typography.bodySmall)
                    }
                    if (row.kind == HealthRowKind.SERVICE) {
                        Text(stringResource(when (report.backgroundPolicy) {
                            HealthBackgroundPolicy.RESTRICTED -> R.string.connection_health_background_restricted
                            HealthBackgroundPolicy.OPTIMIZED -> R.string.connection_health_background_optimized
                            HealthBackgroundPolicy.UNRESTRICTED -> R.string.connection_health_background_unrestricted
                            HealthBackgroundPolicy.UNKNOWN -> R.string.connection_health_background_unknown
                        }), style = MaterialTheme.typography.bodySmall)
                    }
                }
                if (showOutput) {
                    key(peer, row.status, row.observedAt) { mediaOutput(peer) }
                }
                if (liveControl && onRequestControls != null) {
                    ControlUpdateAction(controlUpdate, canRecover = controlRecovery != null, onRequest = onRequestControls)
                    controlRecovery?.invoke()
                }
            }
            Text(stringResource(R.string.connection_health_freshness), style = MaterialTheme.typography.bodySmall)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { onAction(ConnectionHealthAction.BLUETOOTH_SETTINGS) }) {
                    Text(stringResource(R.string.connection_health_bluetooth_settings))
                }
                if (report.permissionRequired || report.backgroundPolicy != HealthBackgroundPolicy.UNRESTRICTED) {
                    OutlinedButton(onClick = { onAction(ConnectionHealthAction.APP_SETTINGS) }) {
                        Text(stringResource(R.string.connection_health_app_settings))
                    }
                }
                if (report.backgroundPolicy == HealthBackgroundPolicy.OPTIMIZED || report.backgroundPolicy == HealthBackgroundPolicy.RESTRICTED) {
                    OutlinedButton(onClick = { onAction(ConnectionHealthAction.BATTERY_SETTINGS) }) {
                        Text(stringResource(R.string.connection_health_battery_settings))
                    }
                }
                if (diagnosticsAvailable) TextButton(onClick = { onAction(ConnectionHealthAction.DIAGNOSTICS) }) {
                    Text(stringResource(R.string.connection_health_diagnostics))
                }
                TextButton(onClick = onRefresh, enabled = !refreshing) {
                    Text(stringResource(if (refreshing) R.string.connection_health_refreshing else R.string.connection_health_refresh))
                }
            }
            if (actionFailed) Text(stringResource(R.string.connection_health_action_failed),
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
        }
    }
}

internal fun healthTitle(kind: HealthRowKind): Int = when (kind) {
    HealthRowKind.MEDIA -> R.string.connection_health_media
    HealthRowKind.CALLS -> R.string.connection_health_calls
    HealthRowKind.CONTROL -> R.string.connection_health_control
    HealthRowKind.SERVICE -> R.string.connection_health_service
}

private fun healthProfileState(state: HealthProfileState): Int = healthStatus(when (state) {
    HealthProfileState.CONNECTED -> HealthStatus.CONNECTED
    HealthProfileState.DISCONNECTED -> HealthStatus.DISCONNECTED
    HealthProfileState.CONNECTING -> HealthStatus.CONNECTING
    HealthProfileState.DISCONNECTING -> HealthStatus.DISCONNECTING
})

internal fun healthStatus(status: HealthStatus): Int = when (status) {
    HealthStatus.NO_DEVICE -> R.string.connection_health_no_device
    HealthStatus.PERMISSION_REQUIRED -> R.string.connection_health_permission
    HealthStatus.BLUETOOTH_OFF -> R.string.connection_health_bluetooth_off
    HealthStatus.UNKNOWN -> R.string.connection_health_unknown
    HealthStatus.STALE -> R.string.connection_health_stale
    HealthStatus.DISCONNECTED -> R.string.connection_health_disconnected
    HealthStatus.CONNECTING -> R.string.connection_health_connecting
    HealthStatus.CONNECTED -> R.string.connection_health_connected
    HealthStatus.DISCONNECTING -> R.string.connection_health_disconnecting
    HealthStatus.WAITING_FOR_DATA -> R.string.connection_health_waiting
    HealthStatus.RECEIVING_DATA -> R.string.connection_health_receiving
    HealthStatus.SERVICE_RESPONDING -> R.string.connection_health_responding
    HealthStatus.SERVICE_STARTING -> R.string.connection_health_starting
    HealthStatus.SERVICE_STOPPED -> R.string.connection_health_stopped
}

private fun healthDetail(row: ConnectionHealthRow): Int = when (row.status) {
    HealthStatus.NO_DEVICE -> R.string.connection_health_detail_no_device
    HealthStatus.PERMISSION_REQUIRED -> R.string.connection_health_detail_permission
    HealthStatus.BLUETOOTH_OFF -> R.string.connection_health_detail_bluetooth_off
    HealthStatus.STALE -> if (row.kind == HealthRowKind.CONTROL) R.string.connection_health_detail_control_stale else R.string.connection_health_detail_stale
    HealthStatus.UNKNOWN -> if (row.kind == HealthRowKind.SERVICE) R.string.connection_health_detail_service_unknown else R.string.connection_health_detail_unknown
    HealthStatus.WAITING_FOR_DATA -> R.string.connection_health_detail_waiting
    HealthStatus.RECEIVING_DATA -> R.string.connection_health_detail_receiving
    HealthStatus.SERVICE_RESPONDING -> R.string.connection_health_detail_responding
    HealthStatus.SERVICE_STARTING -> R.string.connection_health_detail_starting
    HealthStatus.SERVICE_STOPPED -> R.string.connection_health_detail_stopped
    else -> when (row.kind) {
        HealthRowKind.MEDIA -> R.string.connection_health_detail_media
        HealthRowKind.CALLS -> R.string.connection_health_detail_calls
        HealthRowKind.CONTROL -> R.string.connection_health_detail_control_disconnected
        HealthRowKind.SERVICE -> R.string.connection_health_detail_service_unknown
    }
}
