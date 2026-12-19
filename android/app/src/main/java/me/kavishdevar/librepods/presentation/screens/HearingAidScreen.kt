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

package me.kavishdevar.librepods.presentation.screens

import android.util.Log
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredWidthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.BasicAlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import com.kyant.backdrop.backdrops.LayerBackdrop
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import dev.chrisbanes.haze.materials.ExperimentalHazeMaterialsApi
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import me.kavishdevar.librepods.R
import me.kavishdevar.librepods.bluetooth.AACPManager.Companion.ControlCommandIdentifiers
import me.kavishdevar.librepods.data.parseTransparencySettingsResponse
import me.kavishdevar.librepods.data.sendTransparencySettings
import me.kavishdevar.librepods.presentation.components.MaterialButtonStyle
import me.kavishdevar.librepods.presentation.components.StyledButton
import me.kavishdevar.librepods.presentation.components.StyledList
import me.kavishdevar.librepods.presentation.components.StyledListItem
import me.kavishdevar.librepods.presentation.components.StyledToggle
import me.kavishdevar.librepods.presentation.components.modalGlass
import me.kavishdevar.librepods.presentation.theme.DesignSystem
import me.kavishdevar.librepods.presentation.theme.LocalDesignSystem
import me.kavishdevar.librepods.presentation.viewmodel.AirPodsViewModel

private const val TAG = "AccessibilitySettings"

@OptIn(ExperimentalHazeMaterialsApi::class)
@Composable
fun HearingAidScreen(viewModel: AirPodsViewModel, onNavigateHearingAidAdjustments: () -> Unit, onNavigateHearingTest: () -> Unit) {
    val state by viewModel.uiState.collectAsState()
    val backdrop = rememberLayerBackdrop()
    val showDialog = remember { mutableStateOf(false) }
    val aid = ControlCommandIdentifiers.HEARING_AID
    val assist = ControlCommandIdentifiers.HEARING_ASSIST_CONFIG
    val deviceEnabled = state.controlStates[aid]?.getOrNull(1) == 1.toByte() &&
        state.controlStates[assist]?.getOrNull(0) == 1.toByte()
    var enabled by remember {
        mutableStateOf(deviceEnabled)
    }
    var userEdited by remember { mutableStateOf(false) }
    fun send(mode: Byte) {
        viewModel.setControlCommandValue(aid, byteArrayOf(1, mode))
        viewModel.setControlCommandByte(assist, mode)
    }

    ScrollableSettingsPage(spacing = 12.dp, modifier = Modifier.layerBackdrop(backdrop)) {
        LaunchedEffect(deviceEnabled) {
            if (!userEdited) enabled = deviceEnabled
        }
        LaunchedEffect(enabled, userEdited) {
            if (!userEdited) return@LaunchedEffect
            if (enabled) showDialog.value = true else {
                send(2)
                userEdited = false
            }
        }
        val hearingAid = stringResource(R.string.hearing_aid)
        StyledList(title = hearingAid, description = stringResource(R.string.hearing_aid_description)) {
            StyledToggle(label = hearingAid, checked = enabled, onCheckedChange = {
                userEdited = true
                enabled = it
            })
            StyledListItem(name = stringResource(R.string.adjustments), onClick = onNavigateHearingAidAdjustments)
        }
        StyledListItem(name = stringResource(R.string.update_hearing_test), onClick = onNavigateHearingTest)
    }
    EnableHearingAidDialog(showDialog,
        onConfirm = {
            showDialog.value = false
            send(1)
            enabled = true
            userEdited = false
            CoroutineScope(Dispatchers.IO).launch {
                try {
                    if (state.hearingAidData.isEmpty()) {
                        Log.w(TAG, "read failed")
                        return@launch
                    }
                    val parsed = parseTransparencySettingsResponse(state.hearingAidData)
                    if (parsed == null) {
                        Log.w(TAG, "transparency parse failed")
                        return@launch
                    }
                    sendTransparencySettings(viewModel::setATTCharacteristicValue, parsed.copy(enabled = false))
                } catch (e: Exception) {
                    Log.e(TAG, "Error disabling transparency: ${e.message}")
                }
            }
        },
        onDismiss = { userEdited = true; enabled = false; showDialog.value = false },
        backdrop = backdrop
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@ExperimentalHazeMaterialsApi
@Composable
private fun EnableHearingAidDialog(
    showDialog: MutableState<Boolean>,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    backdrop: LayerBackdrop,
) {
    val title = "Enable Hearing Aid"
    val message = "Enabling Hearing Aid will disable Headphone Accommodation and Customized Transparency Mode."
    val actions = listOf("Cancel" to onDismiss, "Enable" to onConfirm)
    AnimatedVisibility(
        visible = showDialog.value,
        enter = scaleIn(initialScale = 1.05f) + fadeIn(),
        exit = scaleOut(targetScale = 1.05f) + fadeOut()
    ) {
        when (LocalDesignSystem.current) {
            DesignSystem.Material -> {
                BasicAlertDialog(
                    onDismissRequest = onDismiss,
                    properties = DialogProperties(
                        dismissOnBackPress = true,
                        dismissOnClickOutside = false
                    )
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(16.dp)
                    ) {
                        Text(title, style = MaterialTheme.typography.titleMediumEmphasized)
                        Text(message, style = MaterialTheme.typography.bodyMedium)
                        Row(modifier = Modifier.align(Alignment.End)) {
                            actions.forEach { (label, click) ->
                                TextButton(onClick = click) { Text(label, style = MaterialTheme.typography.labelMedium) }
                            }
                        }
                    }
                }
            }
            DesignSystem.Apple -> {
                val innerBackdrop = rememberLayerBackdrop()
                val fill = if (isSystemInDarkTheme()) Color(0xFF1F1F1F).copy(alpha = 0.35f) else Color(0xFFE0E0E0).copy(alpha = 0.7f)
                Box(
                    Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.4f)).clickable(enabled = false, onClick = {}),
                    contentAlignment = Alignment.Center
                ) {
                    Box(
                        modifier = Modifier
                            .requiredWidthIn(min = 200.dp, max = 360.dp)
                            .modalGlass(backdrop, innerBackdrop, RoundedCornerShape(48.dp), fill)
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Spacer(modifier = Modifier.height(24.dp))
                            Text(
                                title,
                                style = MaterialTheme.typography.bodyLarge,
                                textAlign = TextAlign.Center,
                                modifier = Modifier.padding(horizontal = 16.dp)
                            )
                            Spacer(modifier = Modifier.height(12.dp))
                            Text(
                                message,
                                style = MaterialTheme.typography.bodyMedium,
                                textAlign = TextAlign.Center,
                                modifier = Modifier.padding(horizontal = 16.dp)
                            )
                            Spacer(modifier = Modifier.height(16.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(0.9f),
                                horizontalArrangement = Arrangement.spacedBy(24.dp)
                            ) {
                                actions.forEachIndexed { index, (label, click) ->
                                    val confirm = index == 1
                                    StyledButton(
                                        onClick = click, backdrop = innerBackdrop, modifier = Modifier.weight(1f),
                                        materialButtonStyle = if (confirm) MaterialButtonStyle.Filled else MaterialButtonStyle.Outlined,
                                        surfaceColor = if (confirm) MaterialTheme.colorScheme.primary else Color.Unspecified
                                    ) {
                                        Text(
                                            label, style = MaterialTheme.typography.bodyMedium,
                                            color = if (confirm) MaterialTheme.colorScheme.onPrimary else Color.Unspecified
                                        )
                                    }
                                }
                            }
                            Spacer(modifier = Modifier.height(24.dp))
                        }
                    }
                }
            }
        }
    }
}
