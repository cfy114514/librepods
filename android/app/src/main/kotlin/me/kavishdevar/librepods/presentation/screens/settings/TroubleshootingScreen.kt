package me.kavishdevar.librepods.presentation.screens.settings

import android.content.ContentResolver
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import me.kavishdevar.librepods.LibrePodsApplication
import me.kavishdevar.librepods.R
import me.kavishdevar.librepods.presentation.ConnectionHealthAction
import me.kavishdevar.librepods.presentation.components.healthStatus
import me.kavishdevar.librepods.presentation.components.healthTitle
import me.kavishdevar.librepods.presentation.components.primitives.StyledButton
import me.kavishdevar.librepods.presentation.components.primitives.StyledList
import me.kavishdevar.librepods.presentation.components.primitives.StyledListItemOrientation
import me.kavishdevar.librepods.presentation.components.primitives.StyledScaffold
import me.kavishdevar.librepods.presentation.components.primitives.styledListItem
import me.kavishdevar.librepods.presentation.openConnectionHealthSettings
import me.kavishdevar.librepods.services.startAccessoryService

internal fun ContentResolver.saveSupportReport(uri: Uri, preview: String): Boolean {
    if (uri.scheme != ContentResolver.SCHEME_CONTENT) return false
    return try {
        val output = openOutputStream(uri) ?: return false
        output.use { it.write(preview.encodeToByteArray()) }
        true
    } catch (_: Exception) {
        false
    }
}

@Composable
internal fun TroubleshootingRoute(navigateBack: (() -> Unit)?) {
    val app = LocalContext.current.applicationContext as LibrePodsApplication
    var report by remember { mutableStateOf<SupportReport?>(null) }
    var refresh by remember { mutableIntStateOf(0) }
    var loading by remember { mutableStateOf(true) }
    var failed by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    var pending by rememberSaveable { mutableStateOf<String?>(null) }
    var saving by remember { mutableStateOf(false) }
    fun message(id: Int) = Toast.makeText(app, id, Toast.LENGTH_SHORT).show()
    val file = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { uri ->
        val preview = pending
        pending = null
        if (uri != null && preview != null) {
            saving = true
            scope.launch {
                try {
                    val ok = withContext(Dispatchers.IO) { app.contentResolver.saveSupportReport(uri, preview) }
                    message(if (ok) R.string.support_saved else R.string.support_failed)
                } finally {
                    saving = false
                }
            }
        }
    }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { refresh++ }
    LaunchedEffect(refresh) {
        loading = true
        failed = false
        try {
            report = withContext(Dispatchers.IO) { app.readSupportReport() }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            report = null
            failed = true
        } finally {
            loading = false
        }
    }

    TroubleshootingScreen(report, loading, failed, pending != null || saving, navigateBack,
        onRefresh = { refresh++ },
        onSettings = { action ->
            if (!openConnectionHealthSettings(app, action)) message(R.string.support_failed)
        },
        onStart = {
            if (!app.startAccessoryService()) message(R.string.support_failed)
            refresh++
        },
        onSave = { preview ->
            // The system picker can outlive the current activity. Save precisely the reviewed text.
            if (pending == null && !saving) {
                pending = preview
                try {
                    file.launch("LibrePods-diagnostics.txt")
                } catch (_: RuntimeException) {
                    pending = null
                    message(R.string.support_failed)
                }
            }
        }
    )
}

@Composable
internal fun TroubleshootingScreen(
    report: SupportReport?,
    loading: Boolean,
    failed: Boolean,
    saving: Boolean,
    navigateBack: (() -> Unit)?,
    onRefresh: () -> Unit,
    onSettings: (ConnectionHealthAction) -> Unit,
    onStart: () -> Unit,
    onSave: (String) -> Unit
) {
    StyledScaffold(title = stringResource(R.string.support_title), navigateBack = navigateBack) { top, bottom ->
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Spacer(Modifier.height(top))
            if (failed) Text(stringResource(R.string.support_failed), color = MaterialTheme.colorScheme.error)
            if (report != null) {
                Text(stringResource(report.advice.message()), style = MaterialTheme.typography.bodyLarge)
            }
            StyledList {
                styledListItem(
                    contentText = stringResource(R.string.connection_health_refresh),
                    enabled = !loading, onClick = onRefresh
                )
                if (report?.advice == SupportAdvice.START_SERVICE) styledListItem(
                    contentText = stringResource(R.string.support_service_start), onClick = onStart
                )
                styledListItem(contentText = stringResource(R.string.connection_health_bluetooth_settings),
                    onClick = { onSettings(ConnectionHealthAction.BLUETOOTH_SETTINGS) })
                styledListItem(contentText = stringResource(R.string.connection_health_app_settings),
                    onClick = { onSettings(ConnectionHealthAction.APP_SETTINGS) })
                if (report?.advice == SupportAdvice.RESTRICTED) styledListItem(
                    contentText = stringResource(R.string.connection_health_battery_settings),
                    onClick = { onSettings(ConnectionHealthAction.BATTERY_SETTINGS) })
            }
            if (report != null) {
                report.devices.forEachIndexed { index, device ->
                    StyledList(title = stringResource(R.string.support_device, index + 1)) {
                        device.rows.forEach { (kind, status) ->
                            val repeated = kind in device.repeated
                            val state = stringResource(healthStatus(status))
                            styledListItem(
                                contentText = stringResource(healthTitle(kind)),
                                supportingText = if (repeated)
                                    "$state\n${stringResource(R.string.connection_health_repeated)}" else state,
                                orientation = StyledListItemOrientation.Vertical
                            )
                        }
                    }
                }
                Text(stringResource(R.string.support_preview), style = MaterialTheme.typography.titleMedium)
                Text(stringResource(R.string.support_privacy), style = MaterialTheme.typography.bodySmall)
                val preview = remember(report) { report.text() }
                SelectionContainer {
                    Text(preview, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall)
                }
                StyledButton(modifier = Modifier.fillMaxWidth(), enabled = !saving && !loading,
                    onClick = { onSave(preview) }) {
                    Text(stringResource(R.string.support_save))
                }
            }
            Spacer(Modifier.height(bottom))
        }
    }
}

private fun SupportAdvice.message() = when (this) {
    SupportAdvice.PERMISSION -> R.string.support_permission
    SupportAdvice.BLUETOOTH -> R.string.support_bluetooth
    SupportAdvice.STORAGE -> R.string.support_storage
    SupportAdvice.START_SERVICE -> R.string.support_service
    SupportAdvice.LOADING -> R.string.devices_loading
    SupportAdvice.PAIR -> R.string.devices_pair_detail
    SupportAdvice.SCAN_RETRY -> R.string.support_scan_retry
    SupportAdvice.SCAN_UNAVAILABLE -> R.string.support_scan_unavailable
    SupportAdvice.REPEATED -> R.string.support_repeated
    SupportAdvice.RECONNECT -> R.string.support_reconnect
    SupportAdvice.WAITING -> R.string.support_waiting
    SupportAdvice.RESTRICTED -> R.string.connection_health_background_restricted
    SupportAdvice.RECEIVING -> R.string.support_receiving
    SupportAdvice.UNKNOWN -> R.string.support_unknown
}
