package me.kavishdevar.librepods.presentation.screens.onboarding

import android.content.Intent
import android.provider.Settings
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material3.Button
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.google.accompanist.permissions.ExperimentalPermissionsApi
import com.google.accompanist.permissions.isGranted
import com.google.accompanist.permissions.rememberMultiplePermissionsState
import com.google.accompanist.permissions.rememberPermissionState
import me.kavishdevar.librepods.presentation.MaterialIcons
import me.kavishdevar.librepods.R
import me.kavishdevar.librepods.presentation.components.ListItemOrientation
import me.kavishdevar.librepods.presentation.components.StyledList
import me.kavishdevar.librepods.presentation.components.StyledListScope
import me.kavishdevar.librepods.presentation.components.StyledListItem

@OptIn(ExperimentalPermissionsApi::class)
@Composable
fun PermissionsPage(
    onBackward: () -> Unit,
    onForward: () -> Unit
) {

    var grantingAll by remember { mutableStateOf(false) }

    val context = LocalContext.current
    var canDrawOverlays by remember { mutableStateOf(Settings.canDrawOverlays(context)) }

    fun individually(request: () -> Unit): () -> Unit = {
        grantingAll = false
        request()
    }

    fun openOverlaySettings() {
        context.startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, "package:${context.packageName}".toUri()))
    }

    val phonePermissionState = rememberMultiplePermissionsState(
        listOf(
            "android.permission.READ_PHONE_STATE",
            "android.permission.ANSWER_PHONE_CALLS"
        )
    ) {
        if (grantingAll && !canDrawOverlays) openOverlaySettings()
    }

    fun requestPhoneOrCheckOverlay() {
        if (!phonePermissionState.allPermissionsGranted) phonePermissionState.launchMultiplePermissionRequest()
        else if (!canDrawOverlays) canDrawOverlays = Settings.canDrawOverlays(context)
    }

    val notificationPermissionState = rememberPermissionState("android.permission.POST_NOTIFICATIONS") {
        if (grantingAll) requestPhoneOrCheckOverlay()
    }

    fun requestRemainingPermissions() {
        if (!notificationPermissionState.status.isGranted) notificationPermissionState.launchPermissionRequest()
        else requestPhoneOrCheckOverlay()
    }

    val bluetoothPermissionsState = rememberMultiplePermissionsState(
        listOf(
            "android.permission.BLUETOOTH_CONNECT",
            "android.permission.BLUETOOTH_SCAN",
            "android.permission.BLUETOOTH",
            "android.permission.BLUETOOTH_ADMIN",
            "android.permission.BLUETOOTH_ADVERTISE"
        )
    ) {
        if (grantingAll) requestRemainingPermissions()
    }

    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        canDrawOverlays = Settings.canDrawOverlays(context)
    }

    OnboardingPage(Modifier.padding(16.dp).fillMaxSize(), spacing = 12.dp) {
        StyledList(title = stringResource(R.string.required_permissions)) {
            PermissionOption(
                stringResource(R.string.bluetooth_permission),
                stringResource(R.string.bluetooth_permission_description),
                bluetoothPermissionsState.allPermissionsGranted,
                MaterialIcons.bluetooth,
                stringResource(R.string.bluetooth_permission),
                individually(bluetoothPermissionsState::launchMultiplePermissionRequest)
            )
        }
        StyledList(title = stringResource(R.string.optional_permissions)) {
            PermissionOption(
                stringResource(R.string.notifications_permission),
                stringResource(R.string.notifications_permission_description),
                notificationPermissionState.status.isGranted,
                MaterialIcons.notifications,
                stringResource(R.string.notifications_permission),
                individually(notificationPermissionState::launchPermissionRequest)
            )
            PermissionOption(
                stringResource(R.string.phone_permission),
                stringResource(R.string.phone_permission_description),
                phonePermissionState.allPermissionsGranted,
                MaterialIcons.call,
                stringResource(R.string.phone_permission),
                individually(phonePermissionState::launchMultiplePermissionRequest)
            )
        }

        StyledListItem(
            name = stringResource(R.string.display_over_other_apps),
            onClick = if (canDrawOverlays) null else individually(::openOverlaySettings),
            description = stringResource(R.string.display_over_other_apps_description),
            orientation = ListItemOrientation.Vertical,
            leadingContent = {
                PermissionIcon(
                    canDrawOverlays,
                    MaterialIcons.stack,
                    stringResource(R.string.display_over_other_apps)
                )
            }
        )

        Spacer(modifier = Modifier.weight(1f))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            PermissionArrow(Icons.AutoMirrored.Default.ArrowBack, stringResource(R.string.back), onClick = onBackward)
            Button(
                onClick = {
                    grantingAll = true
                    if (!bluetoothPermissionsState.allPermissionsGranted) bluetoothPermissionsState.launchMultiplePermissionRequest()
                    else requestRemainingPermissions()
                },
                modifier = Modifier
                    .height(IconButtonDefaults.mediumContainerSize(IconButtonDefaults.IconButtonWidthOption.Narrow).height)
                    .weight(1f),
                enabled = !bluetoothPermissionsState.allPermissionsGranted || !notificationPermissionState.status.isGranted || !phonePermissionState.allPermissionsGranted || !canDrawOverlays
            ) {
                Text(
                    text = stringResource(R.string.grant_all),
                    style = MaterialTheme.typography.labelMedium
                )
            }
            PermissionArrow(Icons.AutoMirrored.Default.ArrowForward, stringResource(R.string.next),
                enabled = bluetoothPermissionsState.allPermissionsGranted, onClick = onForward)
        }
    }
}

@Composable
private fun StyledListScope.PermissionOption(
    name: String,
    description: String,
    granted: Boolean,
    icon: ImageVector,
    iconDescription: String,
    request: () -> Unit
) {
    StyledListItem(
        name = name,
        description = description,
        onClick = if (granted) null else request,
        orientation = ListItemOrientation.Vertical,
        leadingContent = { PermissionIcon(granted, icon, iconDescription) }
    )
}

@Composable
private fun PermissionIcon(granted: Boolean, icon: ImageVector, description: String) {
    val colors = MaterialTheme.colorScheme
    val tint by animateColorAsState(if (granted) colors.onPrimaryContainer else colors.onSurface)
    val background by animateColorAsState(if (granted) colors.primaryContainer else colors.surfaceContainerHighest)
    Box(
        modifier = Modifier.size(48.dp).background(background, MaterialShapes.SoftBurst.normalized().toShape()),
        contentAlignment = Alignment.Center
    ) {
        Icon(icon, contentDescription = description, modifier = Modifier.size(24.dp), tint = tint)
    }
}

@Composable
private fun PermissionArrow(icon: ImageVector, description: String, enabled: Boolean = true, onClick: () -> Unit) {
    FilledIconButton(
        onClick = onClick,
        enabled = enabled,
        modifier = Modifier.minimumInteractiveComponentSize().size(IconButtonDefaults.mediumContainerSize(IconButtonDefaults.IconButtonWidthOption.Narrow)),
        shape = IconButtonDefaults.mediumRoundShape
    ) {
        Icon(icon, description, Modifier.size(IconButtonDefaults.mediumIconSize))
    }
}
