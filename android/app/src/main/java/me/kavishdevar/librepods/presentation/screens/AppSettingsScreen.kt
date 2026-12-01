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

import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.lerp
import androidx.compose.ui.unit.sp
import androidx.core.net.toUri
import androidx.lifecycle.viewmodel.compose.viewModel
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import me.kavishdevar.librepods.BuildConfig
import me.kavishdevar.librepods.R
import me.kavishdevar.librepods.data.AppSetting
import me.kavishdevar.librepods.presentation.viewmodel.AppSettingsUiState
import me.kavishdevar.librepods.presentation.navigation.Screen
import me.kavishdevar.librepods.presentation.components.AppInfoCard
import me.kavishdevar.librepods.presentation.components.DeviceInfoCard
import me.kavishdevar.librepods.presentation.components.StyledBottomSheet
import me.kavishdevar.librepods.presentation.components.StyledIconButton
import me.kavishdevar.librepods.presentation.components.StyledInputField
import me.kavishdevar.librepods.presentation.components.StyledList
import me.kavishdevar.librepods.presentation.components.StyledListItem
import me.kavishdevar.librepods.presentation.components.StyledSlider
import me.kavishdevar.librepods.presentation.components.StyledToggle
import me.kavishdevar.librepods.presentation.theme.sfProFamily
import me.kavishdevar.librepods.presentation.theme.MaterialTypography
import me.kavishdevar.librepods.presentation.viewmodel.AppSettingsViewModel
import me.kavishdevar.librepods.utils.XposedState

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AppSettingsScreen(
    viewModel: AppSettingsViewModel = viewModel(),
    navigate: (Screen) -> Unit,
    navigateToPurchase: () -> Unit
) {
    val context = LocalContext.current
    val scrollState = rememberScrollState()
    val state by viewModel.uiState.collectAsState()

    val backdrop = rememberLayerBackdrop()

    val contactBottomSheet = remember { mutableStateOf(false) }
    val contactFields = remember { listOf(ContactField(R.string.subject), ContactField(R.string.describe_your_issue)) }
    val (subject, issue) = contactFields

    val topPadding = settingsTopPadding(16.dp)
    if (!state.localSettingsReady) {
        Column(
            Modifier.settingsSurface().padding(horizontal = 24.dp, vertical = topPadding),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center
        ) {
            SettingsStatus(loading = !state.localSettingsError, onRetry = viewModel::refreshLocalSettings, align = TextAlign.Center)
        }
        return
    }

    SettingsColumn(
        modifier = Modifier.settingsSurface().layerBackdrop(backdrop).verticalScroll(scrollState),
        topPadding = topPadding
    ) {
        if (state.localSettingsError) {
            SettingsStatus(loading = false, onRetry = viewModel::refreshLocalSettings)
        }

        me.kavishdevar.librepods.presentation.components.BillingStatusNotice(
            state.billingReady, state.billingError, viewModel::refreshBilling)
        PremiumPrompt(state.billingReady && !state.isPremium && state.flag(AppSetting.CONNECTION), navigateToPurchase)
        PremiumExpiryBanner(state.timeUntilFOSSPremiumExpiry)

        SettingFlag(R.string.appearance, AppSetting.MATERIAL, R.string.use_material3e,
            description = null, state = state, setFlag = viewModel::setFlag)

        Spacer(modifier = Modifier.height(16.dp))
        StyledList {
            StyledListItem(name = stringResource(R.string.battery_history), onClick = { navigate(Screen.BatteryHistory) })
            StyledListItem(name = stringResource(R.string.live_translation), onClick = { navigate(Screen.LiveTranslation) })
        }

        if (state.flag(AppSetting.CONNECTION)) {
            SettingFlag(R.string.widget, AppSetting.PHONE_BATTERY, R.string.show_phone_battery_in_widget,
                R.string.show_phone_battery_in_widget_description, state = state, setFlag = viewModel::setFlag)

            FlagList(R.string.popup_animations, popupAnimationsOptions, state, viewModel::setFlag, enabled = true)

            Spacer(modifier = Modifier.height(16.dp))

            FlagList(R.string.conversational_awareness, conversationalAwarenessOptions, state, viewModel::setFlag, enabled = state.isPremium)

            Spacer(modifier = Modifier.height(16.dp))

            StyledSlider(
                label = stringResource(R.string.conversational_awareness_volume),
                value = state.conversationalAwarenessVolume,
                valueRange = 10f..85f,
                snapPoints = listOf(44f),
                startLabel = "10%",
                endLabel = "85%",
                onValueChange = viewModel::setConversationalAwarenessVolume,
                independent = true,
                enabled = state.isPremium
            )


            Spacer(modifier = Modifier.height(16.dp))
            if (context.checkSelfPermission("android.permission.BLUETOOTH_PRIVILEGED") == PackageManager.PERMISSION_GRANTED) {
                SettingFlag(R.string.ear_detection, AppSetting.DISCONNECT_UNWORN, R.string.disconnect_when_not_wearing,
                R.string.disconnect_when_not_wearing_description, state = state, setFlag = viewModel::setFlag)
            }

            FlagList(R.string.takeover_airpods_state, takeoverAirpodsStateOptions, state, viewModel::setFlag, enabled = state.isPremium)

            Spacer(modifier = Modifier.height(16.dp))

            FlagList(R.string.takeover_phone_state, takeoverPhoneStateOptions, state, viewModel::setFlag, enabled = state.isPremium)

            SettingFlag(R.string.advanced_options, AppSetting.ALTERNATE_HEAD, R.string.use_alternate_head_tracking_packets,
                R.string.use_alternate_head_tracking_packets_description, state = state, setFlag = viewModel::setFlag)
            Spacer(modifier = Modifier.height(16.dp))
        } else {
            Box(
                modifier = Modifier
                    .background(MaterialTheme.colorScheme.surfaceContainer)
                    .padding(horizontal = 16.dp)
                    .padding(top = 16.dp, bottom = 2.dp)
            ) {
                Text(
                    text = stringResource(R.string.customizations_unavailable),
                    style = MaterialTypography.bodyMedium,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier
                )
            }
        }

        if (XposedState.isAvailable && XposedState.bluetoothScopeEnabled) {
            val restartBluetoothText = stringResource(R.string.found_offset_restart_bluetooth)
            if (!state.xposedPreferencesReady) {
                Text(
                    text = stringResource(if (state.xposedPreferencesError) R.string.xposed_preferences_unavailable else R.string.xposed_preferences_loading),
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(vertical = 8.dp)
                )
                if (state.xposedPreferencesError) {
                    TextButton(onClick = viewModel::refreshXposedPreferences) {
                        Text(stringResource(R.string.retry_xposed_preferences))
                    }
                }
            }
            fun writeOption(write: (Boolean) -> Boolean): (Boolean) -> Unit = { enabled ->
                if (write(enabled)) Toast.makeText(context, restartBluetoothText, Toast.LENGTH_SHORT).show()
            }
            StyledToggle(
                label = "${stringResource(R.string.act_as_an_apple_device)} (${stringResource(R.string.requires_xposed)})",
                description = stringResource(R.string.apple_identity_model_description),
                checked = state.vendorIdHook, enabled = state.xposedPreferencesReady,
                onCheckedChange = writeOption(viewModel::setVendorIdHook)
            )
            if (Build.VERSION.SDK_INT >= 37) {
                Spacer(Modifier.height(16.dp))
                StyledToggle(
                    label = stringResource(R.string.force_legacy_l2cap_workaround),
                    description = stringResource(R.string.force_legacy_l2cap_workaround_description),
                    checked = state.forceLegacyL2capWorkaround, enabled = state.xposedPreferencesReady,
                    onCheckedChange = writeOption(viewModel::setForceLegacyL2capWorkaround)
                )
            }
        }

        if (!BuildConfig.PLAY_BUILD) {
            Spacer(modifier = Modifier.height(16.dp))
            StyledList {
                StyledListItem(
                    name = stringResource(R.string.troubleshooting),
                    onClick = { navigate(Screen.Troubleshooting) },
                )
            }
        }

        Spacer(modifier = Modifier.height(8.dp))

        StyledList(title = stringResource(R.string.contact)) {
            StyledListItem(
                name = stringResource(R.string.email),
                onClick = { contactBottomSheet.value = true },
            )

            StyledListItem(
                name = stringResource(R.string.discord),
                onClick = {
                    val intent =
                        Intent(Intent.ACTION_VIEW, "https://discord.gg/Ts4wupXcmc".toUri())
                    context.startActivity(intent)
                },
            )

            StyledListItem(
                name = stringResource(R.string.github_issues),
                onClick = {
                    val uri = "https://github.com/kavishdevar/librepods/issues/new".toUri().buildUpon()
                        .appendQueryParameter("template", "01-bug-report-android.yml")
                        .appendQueryParameter("app-source", if (BuildConfig.PLAY_BUILD) "Play" else "GitHub")
                        .appendQueryParameter("app-version", "v${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})")
                        .appendQueryParameter("device", "${Build.MANUFACTURER} ${Build.MODEL}")
                        .appendQueryParameter("android-version", "${Build.ID} (${Build.DISPLAY})")
                        .build()
                    context.startActivity(Intent(Intent.ACTION_VIEW, uri))
                },
            )
        }

        Spacer(modifier = Modifier.height(20.dp))
        DeviceInfoCard()
        Spacer(modifier = Modifier.height(16.dp))
        AppInfoCard { navigate(Screen.ReleaseNotes) }

        Spacer(modifier = Modifier.height(16.dp))

        StyledListItem(
            name = stringResource(R.string.open_source_licenses),
            onClick = { navigate(Screen.OpenSourceLicenses) },
        )

        if (state.showCameraDialog) {
            val dismiss = { viewModel.setShowCameraDialog(false) }
            val isDarkTheme = isSystemInDarkTheme()
            AlertDialog(onDismissRequest = dismiss, title = {
                Text(stringResource(R.string.set_custom_camera_package), fontFamily = sfProFamily, fontWeight = FontWeight.Medium)
            }, text = {
                Column {
                    Text(
                        stringResource(R.string.enter_custom_camera_package),
                        fontFamily = sfProFamily,
                        modifier = Modifier.padding(bottom = 8.dp)
                    )

                    OutlinedTextField(
                        value = state.cameraPackageValue,
                        onValueChange = {
                            viewModel.setCameraPackageValue(it)
                            viewModel.setCameraPackageError(null)
                        },
                        modifier = Modifier.fillMaxWidth(),
                        isError = state.cameraPackageError != null,
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.Ascii,
                            capitalization = KeyboardCapitalization.None
                        ),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = if (isDarkTheme) Color(0xFF007AFF) else Color(0xFF3C6DF5),
                            unfocusedBorderColor = if (isDarkTheme) Color.Gray else Color.LightGray
                        ),
                        supportingText = {
                            state.cameraPackageError?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                        },
                        label = { Text(stringResource(R.string.custom_camera_package)) })
                }
            }, confirmButton = {
                val successText = stringResource(R.string.custom_camera_package_set_success)
                TextButton(
                    onClick = {
                        viewModel.saveCameraPackage()
                        Toast.makeText(context, successText, Toast.LENGTH_SHORT).show()
                    }) {
                    Text("Save", fontFamily = sfProFamily, fontWeight = FontWeight.Medium)
                }
            }, dismissButton = {
                TextButton(onClick = dismiss) {
                    Text("Cancel", fontFamily = sfProFamily, fontWeight = FontWeight.Medium)
                }
            })
        }
    }

    StyledBottomSheet(
        visible = contactBottomSheet.value,
        onDismiss = { contactBottomSheet.value = false },
        backdrop = backdrop
    ) { innerBackdrop, progress ->
        val isDarkTheme = isSystemInDarkTheme()
        val animatedPadding = lerp(16.dp, 2.dp, progress)
        val canSend = contactFields.all { it.input.text.isNotEmpty() }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = animatedPadding)
                .padding(bottom = 16.dp),
        ) {
           Row(
               modifier = Modifier
                   .fillMaxWidth()
                   .padding(bottom = 16.dp),
               horizontalArrangement = Arrangement.SpaceBetween,
               verticalAlignment = Alignment.CenterVertically
           ) {
               StyledIconButton(
                   icon = "\uDBC0\uDD84",
                   backdrop = innerBackdrop,
                   onClick = { contactBottomSheet.value = false }
               )
               Text (
                   text = stringResource(R.string.describe_your_issue),
                   style = TextStyle(
                       fontSize = 18.sp,
                       fontFamily = sfProFamily,
                       fontWeight = FontWeight.Bold,
                       textAlign = TextAlign.Center,
                       color = if (isDarkTheme) Color.White else Color.Black
                   )
               )
               StyledIconButton(
                   icon = "\uDBC0\uDE1F",
                   backdrop = innerBackdrop,
                   surfaceColor = if (isDarkTheme) Color(0xFF0091FF) else Color(0xFF0088FF),
                   iconTint = if (canSend) Color.White else Color.Gray,
                   enabled = canSend,
                   onClick = {
                       contactBottomSheet.value = false
                       val details = listOf(
                           "----------",
                           "Phone details:",
                           "MANUFACTURER: ${Build.MANUFACTURER}",
                           "MODEL: ${Build.MODEL} (${Build.PRODUCT})",
                           "DISPLAY_VERSION: ${Build.DISPLAY}",
                           "ID: ${Build.ID} (SDK ${Build.VERSION.SDK_INT_FULL})",
                           "Xposed enabled/active: ${XposedState.isAvailable}/${XposedState.bluetoothScopeEnabled}",
                           "",
                           "App details:",
                           "VERSION: ${BuildConfig.VERSION_NAME}",
                           "VERSION_CODE: ${BuildConfig.VERSION_CODE}",
                           "FLAVOR: ${BuildConfig.FLAVOR}",
                           "BUILD_TYPE: ${BuildConfig.BUILD_TYPE}"
                       ).joinToString("\n")
                       context.composeSupportEmail("contact@kavish.xyz", "LibrePods: ${subject.input.text}", "${issue.input.text}\n\n$details")
                       contactFields.forEach { it.input.clearText() }
                   }
               )
           }

            contactFields.forEachIndexed { index, field ->
                Spacer(Modifier.height(if (index == 0) 8.dp else 12.dp))
                StyledInputField(
                    inputState = field.input, focusRequester = field.focus,
                    placeholder = stringResource(field.label), singleLine = index == 0, forceApple = true
                )
            }
        }
    }
}

private class ContactField(val label: Int) {
    val input = TextFieldState()
    val focus = FocusRequester()
}

private data class FlagOption(val key: AppSetting, val label: Int, val description: Int)

private val popupAnimationsOptions = listOf(
    FlagOption(AppSetting.BOTTOM_POPUP, R.string.show_bottom_sheet_popup, R.string.show_bottom_sheet_popup_description),
    FlagOption(AppSetting.ISLAND_POPUP, R.string.show_island_popup, R.string.show_island_popup_description)
)

private val conversationalAwarenessOptions = listOf(
    FlagOption(AppSetting.PAUSE_CONVERSATION, R.string.conversational_awareness_pause_music, R.string.conversational_awareness_pause_music_description),
    FlagOption(AppSetting.RELATIVE_VOLUME, R.string.relative_conversational_awareness_volume, R.string.relative_conversational_awareness_volume_description)
)

private val takeoverAirpodsStateOptions = listOf(
    FlagOption(AppSetting.TAKEOVER_DISCONNECTED, R.string.takeover_disconnected, R.string.takeover_disconnected_desc),
    FlagOption(AppSetting.TAKEOVER_IDLE, R.string.takeover_idle, R.string.takeover_idle_desc),
    FlagOption(AppSetting.TAKEOVER_MUSIC, R.string.takeover_music, R.string.takeover_music_desc),
    FlagOption(AppSetting.TAKEOVER_CALL, R.string.takeover_call, R.string.takeover_call_desc)
)

private val takeoverPhoneStateOptions = listOf(
    FlagOption(AppSetting.TAKEOVER_RINGING, R.string.takeover_ringing_call, R.string.takeover_ringing_call_desc),
    FlagOption(AppSetting.TAKEOVER_MEDIA, R.string.takeover_media_start, R.string.takeover_media_start_desc)
)

@Composable
private fun FlagList(
    title: Int, options: List<FlagOption>, state: AppSettingsUiState,
    setFlag: (AppSetting, Boolean) -> Unit, enabled: Boolean
) {
    StyledList(title = stringResource(title)) {
        for (option in options) {
            SettingFlag(null, option.key, option.label, option.description, state, setFlag, enabled)
        }
    }
}

@Composable
private fun SettingFlag(
    title: Int?, key: AppSetting, label: Int, description: Int?, state: AppSettingsUiState,
    setFlag: (AppSetting, Boolean) -> Unit, enabled: Boolean = state.isPremium
) {
    StyledToggle(
        title = title?.let { stringResource(it) },
        label = stringResource(label),
        description = description?.let { stringResource(it) },
        checked = state.flag(key),
        onCheckedChange = { setFlag(key, it) },
        enabled = enabled
    )
}

@Composable
private fun SettingsStatus(loading: Boolean, onRetry: () -> Unit, align: TextAlign? = null) {
    Text(
        stringResource(if (loading) R.string.local_settings_loading else R.string.local_settings_error),
        color = if (loading) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.error,
        textAlign = align
    )
    if (!loading) TextButton(onClick = onRetry) { Text(stringResource(R.string.startup_settings_retry)) }
}
