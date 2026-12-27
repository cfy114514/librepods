package me.kavishdevar.librepods.presentation.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import me.kavishdevar.librepods.R
import me.kavishdevar.librepods.core.bluetooth.aacp.AACPManager
import me.kavishdevar.librepods.core.bluetooth.aacp.ControlRequest
import me.kavishdevar.librepods.core.bluetooth.aacp.ControlUpdateStatus
import me.kavishdevar.librepods.presentation.components.primitives.StyledConfirmationDialog

@Composable
internal fun RequestControlUpdates(controls: AACPManager, session: Long, needHoldModes: Boolean = false) {
    key(controls, session) {
        val update by controls.controlUpdates.collectAsState()
        val scope = rememberCoroutineScope()
        val current = update?.takeIf { it.session == session }
        val target = if (needHoldModes) ControlRequest.HoldModes else ControlRequest.All
        val status = current?.takeIf { it.request == target || it.status == ControlUpdateStatus.WAITING }?.status
        ControlUpdateAction(status, current?.allows(target) != false) {
            scope.launch { controls.requestControlUpdates(session, needHoldModes) }
        }
    }
}

@Composable
internal fun ControlUpdateAction(
    status: ControlUpdateStatus?, enabled: Boolean = status == null,
    canRecover: Boolean = false, onRequest: () -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        OutlinedButton(onClick = onRequest, enabled = enabled) {
            Text(stringResource(R.string.control_request))
        }
        if (status != null) {
            val label = when (status) {
                ControlUpdateStatus.WAITING -> R.string.control_request_waiting
                ControlUpdateStatus.RECEIVED -> R.string.control_request_received
                ControlUpdateStatus.NO_REPLY -> if (canRecover) R.string.control_recovery_quiet else R.string.control_request_quiet
                ControlUpdateStatus.NOT_SENT -> R.string.control_request_unsent
            }
            Text(
                stringResource(label), style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }
            )
        }
    }
}

@Composable
internal fun ControlRecoveryAction(onConfirm: () -> Unit) {
    var asking by remember { mutableStateOf(false) }
    val label = stringResource(R.string.control_recovery)
    OutlinedButton(onClick = { asking = true }) { Text(label) }
    StyledConfirmationDialog(
        visible = asking,
        title = label,
        message = stringResource(R.string.control_recovery_detail),
        confirmText = stringResource(R.string.control_recovery_confirm),
        dismissText = stringResource(R.string.cancel),
        onConfirm = {
            if (asking) {
                asking = false
                onConfirm()
            }
        },
        onDismiss = { asking = false }
    )
}
