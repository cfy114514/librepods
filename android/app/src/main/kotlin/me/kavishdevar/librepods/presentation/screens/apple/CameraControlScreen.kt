/*
    LibrePods - AirPods liberated from Apple’s ecosystem
    Copyright (C) 2025 LibrePods contributors

    This program is free software: you can redistribute it and/or modify
    it under the terms of the GNU General Public License as published by
    the Free Software Foundation, either version 3 of the License, or
    any later version.

    This program is distributed in the hope that it will be useful,
    but WITHOUT ANY WARRANTY; without even the implied warranty of
    MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
    GNU General Public License for more details.

    You should have received a copy of the GNU General Public License
    along with this program.  If not, see <https://www.gnu.org/licenses/>.
*/

package me.kavishdevar.librepods.presentation.screens.apple

import android.content.Intent
import android.provider.Settings
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import me.kavishdevar.librepods.R
import me.kavishdevar.librepods.core.devices.AppleSettings
import me.kavishdevar.librepods.core.devices.CameraGesture
import me.kavishdevar.librepods.presentation.components.primitives.StyledButton
import me.kavishdevar.librepods.presentation.components.primitives.StyledInputField
import me.kavishdevar.librepods.presentation.components.primitives.StyledList
import me.kavishdevar.librepods.presentation.components.primitives.StyledListItem
import me.kavishdevar.librepods.presentation.components.primitives.StyledScaffold
import me.kavishdevar.librepods.presentation.components.primitives.styledListItem
import me.kavishdevar.librepods.services.LibrePodsAccessibilityService
import me.kavishdevar.librepods.shortcuts.validCameraPackage

internal fun CameraGesture.label() = when (this) {
    CameraGesture.OFF -> R.string.off
    CameraGesture.SINGLE_PRESS -> R.string.press_once
    CameraGesture.LONG_PRESS -> R.string.press_and_hold_airpods
}

@Composable
internal fun CameraControlScreen(
    settings: AppleSettings,
    updateSettings: ((AppleSettings) -> AppleSettings) -> Unit,
    navigateBack: (() -> Unit)?
) {
    val context = LocalContext.current
    val focus = LocalFocusManager.current
    val service by LibrePodsAccessibilityService.instance.collectAsState()
    val camera = rememberTextFieldState(settings.cameraPackage.orEmpty())
    val name = camera.text.toString().trim()
    val valid = remember(name) { name.isEmpty() || validCameraPackage(name) }
    StyledScaffold(title = stringResource(R.string.camera_remote), navigateBack = navigateBack) { top, bottom ->
        Column(
            modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Spacer(Modifier.height(top))
            Text(stringResource(R.string.camera_remote_requirements), style = MaterialTheme.typography.bodyMedium)
            StyledListItem(
                contentText = stringResource(R.string.accessibility_service),
                supportingText = stringResource(if (service != null) R.string.on else R.string.off),
                onClick = {
                    try {
                        context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
                    } catch (_: RuntimeException) {
                        Toast.makeText(context, R.string.camera_listener_unavailable, Toast.LENGTH_SHORT).show()
                    }
                }
            )
            StyledList(
                title = stringResource(R.string.camera_control),
                description = stringResource(R.string.camera_remote_detail)
            ) {
                CameraGesture.entries.forEach { gesture ->
                    styledListItem(
                        contentText = stringResource(gesture.label()),
                        selected = settings.cameraGesture == gesture,
                        onClick = { updateSettings { it.copy(cameraGesture = gesture) } }
                    )
                }
            }
            StyledInputField(
                inputState = camera,
                focusRequester = remember { FocusRequester() },
                placeholder = stringResource(R.string.camera_package_hint)
            )
            Text(
                stringResource(if (valid) R.string.camera_package_help else R.string.camera_package_invalid),
                color = if (valid) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodySmall
            )
            StyledButton(
                modifier = Modifier.fillMaxWidth(),
                enabled = valid && name != settings.cameraPackage.orEmpty(),
                onClick = {
                    updateSettings { it.copy(cameraPackage = name.ifEmpty { null }) }
                    focus.clearFocus()
                    Toast.makeText(context, R.string.custom_camera_package_set_success, Toast.LENGTH_SHORT).show()
                }
            ) { Text(stringResource(R.string.camera_save_package)) }
            Spacer(Modifier.height(bottom))
        }
    }
}
