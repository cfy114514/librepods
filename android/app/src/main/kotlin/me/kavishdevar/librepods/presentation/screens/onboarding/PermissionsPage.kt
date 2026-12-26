package me.kavishdevar.librepods.presentation.screens.onboarding

import android.Manifest
import android.content.Intent
import android.provider.Settings
import android.widget.Toast
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.NonRestartableComposable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.core.net.toUri
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.google.accompanist.permissions.isGranted
import com.google.accompanist.permissions.rememberMultiplePermissionsState
import com.google.accompanist.permissions.rememberPermissionState
import me.kavishdevar.librepods.R
import me.kavishdevar.librepods.presentation.components.primitives.StyledList
import me.kavishdevar.librepods.presentation.components.primitives.StyledListItemOrientation
import me.kavishdevar.librepods.presentation.components.primitives.StyledListScope
import me.kavishdevar.librepods.presentation.components.primitives.styledListItem
import me.kavishdevar.librepods.presentation.icons.MaterialIcons
import me.kavishdevar.librepods.presentation.utils.rememberHealthWritePermission
import me.kavishdevar.librepods.services.hasBluetoothAccess
import me.kavishdevar.librepods.services.requiredBluetoothPermissions

@Composable
fun PermissionsPage(
    onBackward: () -> Unit,
    onForward: () -> Unit
) {
    var grantingAll by rememberSaveable { mutableStateOf(false) }
    var bluetoothDenied by rememberSaveable { mutableStateOf(false) }
    val context = LocalContext.current
    val canDrawOverlays = remember { mutableStateOf(Settings.canDrawOverlays(context)) }

    fun requestOverlay() {
        grantingAll = false
        if (Settings.canDrawOverlays(context)) return
        try {
            context.startActivity(Intent(
                Settings.ACTION_MANAGE_OVERLAY_PERMISSION, "package:${context.packageName}".toUri()
            ))
        } catch (_: RuntimeException) {
            Toast.makeText(context, R.string.permission_overlay_unavailable, Toast.LENGTH_LONG).show()
        }
    }

    val healthPermissions = rememberHealthWritePermission {
        if (grantingAll) requestOverlay()
    }

    fun requestOptionalHealth() {
        if (healthPermissions.available && !healthPermissions.granted) healthPermissions.request()
        else requestOverlay()
    }

    val phonePermissionState = rememberMultiplePermissionsState(
        listOf(Manifest.permission.READ_PHONE_STATE, Manifest.permission.ANSWER_PHONE_CALLS)
    ) {
        if (grantingAll) requestOptionalHealth()
    }

    fun requestCalls() {
        if (!phonePermissionState.allPermissionsGranted) phonePermissionState.launchMultiplePermissionRequest()
        else requestOptionalHealth()
    }

    val notificationPermissionState = rememberPermissionState(Manifest.permission.POST_NOTIFICATIONS) {
        if (grantingAll) requestCalls()
    }

    fun requestNotifications() {
        if (!notificationPermissionState.status.isGranted) notificationPermissionState.launchPermissionRequest()
        else requestCalls()
    }

    val bluetoothPermissionsState = rememberMultiplePermissionsState(requiredBluetoothPermissions) {
        bluetoothDenied = !context.hasBluetoothAccess()
        if (bluetoothDenied) grantingAll = false
        else if (grantingAll) requestNotifications()
    }

    val lifecycleOwner = LocalLifecycleOwner.current

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                canDrawOverlays.value = Settings.canDrawOverlays(context)
            }
        }

        lifecycleOwner.lifecycle.addObserver(observer)

        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    val background = MaterialTheme.colorScheme.surfaceContainerLow
    val bluetoothGranted = bluetoothPermissionsState.allPermissionsGranted
    val notificationsGranted = notificationPermissionState.status.isGranted
    val phoneGranted = phonePermissionState.allPermissionsGranted
    val allGranted = bluetoothGranted && notificationsGranted && phoneGranted &&
        (!healthPermissions.available || healthPermissions.granted) && canDrawOverlays.value

    Column(
        Modifier.fillMaxSize().background(background, RoundedCornerShape(36.dp)).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Column(
            modifier = Modifier.weight(1f).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            StyledList(title = stringResource(R.string.required_permissions), surfaceColor = background) {
                permissionRow(
                    bluetoothGranted, MaterialIcons.Bluetooth, R.string.bluetooth,
                    R.string.permission_description_bluetooth
                ) {
                    grantingAll = false
                    bluetoothPermissionsState.launchMultiplePermissionRequest()
                }
                if (!bluetoothGranted &&
                    (bluetoothDenied || bluetoothPermissionsState.shouldShowRationale)
                ) {
                    styledListItem(
                        contentText = stringResource(R.string.permission_open_settings),
                        supportingText = stringResource(R.string.permission_bluetooth_recovery),
                        orientation = StyledListItemOrientation.Vertical,
                        onClick = {
                            try {
                                context.startActivity(Intent(
                                    Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                    "package:${context.packageName}".toUri()
                                ))
                            } catch (_: RuntimeException) {
                                Toast.makeText(context, R.string.permission_bluetooth_recovery, Toast.LENGTH_LONG).show()
                            }
                        }
                    )
                }
            }

            StyledList(title = stringResource(R.string.optional_permissions), surfaceColor = background) {
                permissionRow(
                    notificationsGranted, MaterialIcons.Notifications, R.string.notifications,
                    R.string.permission_description_notification
                ) {
                    grantingAll = false
                    notificationPermissionState.launchPermissionRequest()
                }
                permissionRow(
                    phoneGranted, MaterialIcons.Call, R.string.phone, R.string.permission_description_phone
                ) {
                    grantingAll = false
                    phonePermissionState.launchMultiplePermissionRequest()
                }
                if (healthPermissions.available) {
                    permissionRow(
                        healthPermissions.granted, MaterialIcons.VitalSigns, R.string.permission_healthconnect,
                        R.string.permission_description_healthconnect
                    ) {
                        grantingAll = false
                        healthPermissions.request()
                    }
                }
                permissionRow(
                    canDrawOverlays.value, MaterialIcons.Overlay, R.string.permission_overlay,
                    R.string.permission_description_overlay, ::requestOverlay
                )
            }
            OutlinedButton(
                onClick = {
                    grantingAll = true
                    if (!bluetoothGranted) bluetoothPermissionsState.launchMultiplePermissionRequest()
                    else requestNotifications()
                },
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                enabled = !allGranted
            ) {
                Text(stringResource(R.string.permissions_grant_all), textAlign = TextAlign.Center)
            }
        }

        // Navigation stays outside the scrolling list. Nearby devices are
        // sufficient to continue even when every optional permission is denied.
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            FilledTonalIconButton(onClick = onBackward, modifier = Modifier.size(52.dp)) {
                Icon(Icons.AutoMirrored.Default.ArrowBack, stringResource(R.string.back))
            }
            val label = stringResource(R.string.permissions_continue)
            Button(
                onClick = {
                    grantingAll = false
                    if (context.hasBluetoothAccess()) onForward()
                    else {
                        bluetoothDenied = true
                        bluetoothPermissionsState.launchMultiplePermissionRequest()
                    }
                },
                modifier = Modifier.weight(1f).heightIn(min = 52.dp).semantics { contentDescription = label },
                enabled = bluetoothGranted,
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp)
            ) {
                Text(
                    text = label,
                    modifier = Modifier.weight(1f, fill = false).width(IntrinsicSize.Max),
                    style = MaterialTheme.typography.titleMedium.copy(lineHeight = 1.3.em),
                    autoSize = TextAutoSize.StepBased(12.sp, 16.sp, 0.5.sp),
                    maxLines = 1,
                    textAlign = TextAlign.Center
                )
                Spacer(Modifier.width(8.dp))
                Icon(Icons.AutoMirrored.Default.ArrowForward, contentDescription = null)
            }
        }
    }
}

@Composable
@NonRestartableComposable
private fun StyledListScope.permissionRow(
    granted: Boolean,
    icon: ImageVector,
    title: Int,
    summary: Int,
    request: () -> Unit
) {
    val label = stringResource(if (granted) R.string.permission_granted else R.string.permission_not_granted)
    styledListItem(
        modifier = Modifier.semantics { stateDescription = label },
        contentText = stringResource(title),
        supportingText = stringResource(summary),
        onClick = if (granted) null else request,
        orientation = StyledListItemOrientation.Vertical,
        leadingContent = {
            val colors = MaterialTheme.colorScheme
            val container by animateColorAsState(if (granted) colors.primaryContainer else colors.surfaceVariant)
            val tint by animateColorAsState(if (granted) colors.onPrimaryContainer else colors.onSurfaceVariant)
            val shape = remember { MaterialShapes.SoftBurst.normalized() }.toShape()
            Box(Modifier.size(44.dp).background(container, shape), contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = if (granted) MaterialIcons.Check else icon,
                    contentDescription = null,
                    tint = tint,
                    modifier = Modifier.size(24.dp)
                )
            }
        }
    )
}
