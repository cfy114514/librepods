package me.kavishdevar.librepods.presentation.screens.apple

import android.bluetooth.BluetoothAdapter
import android.companion.AssociationInfo
import android.companion.AssociationRequest
import android.companion.BluetoothDeviceFilter
import android.companion.CompanionDeviceManager
import android.content.IntentSender
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.RequiresApi
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import me.kavishdevar.librepods.R
import me.kavishdevar.librepods.presentation.components.primitives.StyledButton
import java.util.Locale

private enum class Access { Checking, Ready, Pending, Allowed, Failed }

@RequiresApi(37)
internal fun bluetoothControlRequest(address: String): AssociationRequest {
    require(BluetoothAdapter.checkBluetoothAddress(address))
    return AssociationRequest.Builder()
        .addDeviceFilter(BluetoothDeviceFilter.Builder().setAddress(address).build())
        .setSingleDevice(true)
        .setForceConfirmation(true)
        .build()
}

@Composable
internal fun BluetoothControl(peer: String, session: Long, current: () -> Boolean) {
    if (Build.VERSION.SDK_INT < 37) return
    val context = LocalContext.current
    val address = remember(peer) { peer.uppercase(Locale.ROOT) }
    if (!BluetoothAdapter.checkBluetoothAddress(address)) return
    val manager = remember(context) {
        if (context.packageManager.hasSystemFeature(PackageManager.FEATURE_COMPANION_DEVICE_SETUP)) {
            context.getSystemService(CompanionDeviceManager::class.java)
        } else null
    } ?: return
    key(address, session) { BluetoothConfirmation(manager, address, current) }
}

@RequiresApi(37)
@Composable
private fun BluetoothConfirmation(manager: CompanionDeviceManager, address: String, current: () -> Boolean) {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val scope = rememberCoroutineScope()
    val active by rememberUpdatedState(current)
    var access by remember { mutableStateOf(Access.Checking) }
    var generation by remember { mutableIntStateOf(0) }

    fun refresh() {
        generation++
        access = Access.Checking
    }

    // Association status can change in Settings, independently of the chooser result.
    LifecycleResumeEffect(manager) {
        if (access != Access.Checking) refresh()
        onPauseOrDispose { }
    }
    val confirm = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) {
        refresh()
    }
    val lookup = generation
    LaunchedEffect(lookup) {
        if (access == Access.Pending) {
            // A vendor service can disappear before delivering the chooser.
            delay(45_000)
            if (lookup == generation && access == Access.Pending && active()) refresh()
            return@LaunchedEffect
        }
        if (access != Access.Checking) return@LaunchedEffect
        val result = try {
            val allowed = withContext(Dispatchers.IO) {
                manager.myAssociations.any {
                    !it.isSelfManaged && it.deviceMacAddress?.toString().equals(address, ignoreCase = true)
                }
            }
            if (allowed) Access.Allowed else Access.Ready
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: RuntimeException) {
            Access.Failed
        }
        if (generation == lookup && active()) access = result
    }

    fun ask() {
        if (access != Access.Ready || !active() || !lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) return
        access = Access.Pending
        val request = ++generation
        fun pending() = scope.isActive && active() && generation == request && access == Access.Pending
        val callback = object : CompanionDeviceManager.Callback() {
            private var launched = false

            override fun onAssociationPending(intentSender: IntentSender) {
                if (!pending() || launched || !lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) return
                launched = true
                try {
                    confirm.launch(IntentSenderRequest.Builder(intentSender).build())
                } catch (_: RuntimeException) {
                    access = Access.Failed
                }
            }

            override fun onAssociationCreated(associationInfo: AssociationInfo) {
                if (pending()) refresh()
            }

            override fun onFailure(errorMessage: CharSequence?) {
                if (pending()) access = Access.Failed
            }
        }
        try {
            manager.associate(bluetoothControlRequest(address), context.mainExecutor, callback)
        } catch (_: RuntimeException) {
            if (pending()) access = Access.Failed
        }
    }

    Column(Modifier.fillMaxWidth().padding(bottom = 12.dp)) {
        when (access) {
            Access.Allowed -> Text(
                stringResource(R.string.bluetooth_control_enabled),
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }
            )
            else -> StyledButton(
                modifier = Modifier.fillMaxWidth(),
                isInteractive = false,
                enabled = access == Access.Ready || access == Access.Failed,
                onClick = { if (access == Access.Failed) refresh() else ask() }
            ) {
                val label = when (access) {
                    Access.Failed -> R.string.storage_retry
                    Access.Pending -> R.string.bluetooth_control_pending
                    else -> R.string.allow_bluetooth_control
                }
                Text(stringResource(label), style = MaterialTheme.typography.bodyMedium)
            }
        }
        Text(
            stringResource(when (access) {
                Access.Failed -> R.string.bluetooth_control_failed
                Access.Allowed -> R.string.bluetooth_control_detail
                else -> R.string.bluetooth_control_prompt
            }),
            Modifier.padding(horizontal = 4.dp, vertical = 8.dp),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}
