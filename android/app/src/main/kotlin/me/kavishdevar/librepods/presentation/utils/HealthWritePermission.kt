package me.kavishdevar.librepods.presentation.utils

import android.content.Intent
import android.health.connect.HealthConnectManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.PermissionController
import androidx.health.connect.client.permission.HealthPermission
import androidx.health.connect.client.records.HeartRateRecord
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.CancellationException
import me.kavishdevar.librepods.LibrePodsApplication

internal data class HealthWritePermission(
    val available: Boolean,
    val granted: Boolean,
    val request: () -> Unit
)

/** The Health Connect provider uses its own permission activity on Android 13. */
@Composable
internal fun rememberHealthWritePermission(onResult: () -> Unit = {}): HealthWritePermission {
    val app = LocalContext.current.applicationContext as? LibrePodsApplication
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val permission = remember { HealthPermission.getWritePermission(HeartRateRecord::class) }
    var available by remember { mutableStateOf(false) }
    var granted by remember { mutableStateOf(false) }
    val completed by rememberUpdatedState(onResult)
    val contract = remember { PermissionController.createRequestPermissionResultContract() }
    val launcher = rememberLauncherForActivityResult(contract) {
        granted = permission in it
        app?.activeService?.value?.healthPermissionChanged()
        completed()
    }
    LaunchedEffect(app, lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            try {
                val client = app?.healthConnectClient
                val current = client != null && permission in client.permissionController.getGrantedPermissions()
                if (available && current != granted) app?.activeService?.value?.healthPermissionChanged()
                granted = current
                available = client != null
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                available = false
                granted = false
            }
        }
    }
    return HealthWritePermission(available, granted) {
        try {
            launcher.launch(setOf(permission))
        } catch (_: RuntimeException) {
            available = false
            completed()
        }
    }
}

/** Prefer the app-specific page on Android 14+. Standalone Health Connect on
 * Android 13 and some OEMs only expose the provider settings home. */
internal fun openHealthAccess(packageName: String, launch: (Intent) -> Unit): Boolean {
    val actions = buildList {
        if (Build.VERSION.SDK_INT >= 34) {
            add(Intent(HealthConnectManager.ACTION_MANAGE_HEALTH_PERMISSIONS)
                .putExtra(Intent.EXTRA_PACKAGE_NAME, packageName))
        }
        add(Intent(HealthConnectClient.ACTION_HEALTH_CONNECT_SETTINGS))
    }
    return actions.any {
        try {
            launch(it)
            true
        } catch (_: RuntimeException) {
            false
        }
    }
}
