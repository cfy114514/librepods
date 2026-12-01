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

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.lifecycle.viewmodel.compose.viewModel
import me.kavishdevar.librepods.BuildConfig
import me.kavishdevar.librepods.R
import me.kavishdevar.librepods.data.AppSetting
import me.kavishdevar.librepods.presentation.components.AppInfoCard
import me.kavishdevar.librepods.presentation.components.BillingStatusNotice
import me.kavishdevar.librepods.presentation.components.DeviceInfoCard
import me.kavishdevar.librepods.presentation.components.InfoRow
import me.kavishdevar.librepods.presentation.components.StyledList
import me.kavishdevar.librepods.presentation.components.StyledSlider
import me.kavishdevar.librepods.presentation.components.StyledToggle
import me.kavishdevar.librepods.presentation.components.ToggleOption
import me.kavishdevar.librepods.presentation.navigation.Screen
import me.kavishdevar.librepods.presentation.viewmodel.AppSettingsUiState
import me.kavishdevar.librepods.presentation.viewmodel.AppSettingsViewModel
import me.kavishdevar.librepods.utils.XposedState

@Composable
fun AppSettingsScreen(
    viewModel: AppSettingsViewModel = viewModel(),
    navigate: (Screen) -> Unit,
    navigateToPurchase: () -> Unit
) {
    val state by viewModel.uiState.collectAsState()
    val context = LocalContext.current
    val scroll = rememberScrollState()
    val contactDraft = remember { ContactDraft() }
    val connected = state.flag(AppSetting.CONNECTION)
    if (!state.localSettingsReady) {
        Column(Modifier.settingsSurface().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center) {
            LocalSettingsStatus(state.localSettingsError, viewModel::refreshLocalSettings)
        }
        return
    }

    @Composable fun Flags(group: FlagGroup, enabled: Boolean = state.isPremium) {
        StyledList(title = stringResource(group.title)) {
            for (row in group.rows) {
                ToggleOption(row.label, state.flag(row.key), { viewModel.setFlag(row.key, it) }, row.description, enabled)
            }
        }
    }

    SettingsColumn(Modifier.settingsSurface().verticalScroll(scroll), spacing = 12.dp, topPadding = settingsTopPadding(16.dp)) {
        if (state.localSettingsError) LocalSettingsStatus(true, viewModel::refreshLocalSettings)
        BillingStatusNotice(state.billingReady, state.billingError, viewModel::refreshBilling)
        PremiumPrompt(state.billingReady && !state.isPremium && connected, navigateToPurchase)
        PremiumExpiryBanner(state.timeUntilFOSSPremiumExpiry)

        Flags(FlagGroup.Appearance)
        StyledList {
            InfoRow(R.string.battery_history) { navigate(Screen.BatteryHistory) }
            InfoRow(R.string.live_translation) { navigate(Screen.LiveTranslation) }
        }
        if (connected) {
            Flags(FlagGroup.Widget)
            Flags(FlagGroup.Popups, enabled = true)
            Flags(FlagGroup.Conversation)
            StyledSlider(
                label = stringResource(R.string.conversational_awareness_volume),
                value = state.conversationalAwarenessVolume, onValueChange = viewModel::setConversationalAwarenessVolume,
                valueRange = 10f..85f, snapPoints = listOf(44f), startLabel = "10%", endLabel = "85%",
                independent = true, enabled = state.isPremium
            )
            if (context.checkSelfPermission("android.permission.BLUETOOTH_PRIVILEGED") == PackageManager.PERMISSION_GRANTED) {
                Flags(FlagGroup.EarDetection)
            }
            Flags(FlagGroup.TakeoverAirPods)
            Flags(FlagGroup.TakeoverPhone)
            Flags(FlagGroup.Advanced)
        } else {
            Text(stringResource(R.string.customizations_unavailable), color = MaterialTheme.colorScheme.primary)
        }
        if (XposedState.isAvailable && XposedState.bluetoothScopeEnabled) XposedOptions(state, viewModel)
        if (!BuildConfig.PLAY_BUILD) {
            StyledList { InfoRow(R.string.troubleshooting) { navigate(Screen.Troubleshooting) } }
        }

        ContactSection(contactDraft)
        DeviceInfoCard()
        AppInfoCard { navigate(Screen.ReleaseNotes) }
        StyledList { InfoRow(R.string.open_source_licenses) { navigate(Screen.OpenSourceLicenses) } }
    }
    if (state.showCameraDialog) CameraPackageDialog(state, viewModel)
}

private class Flag(val key: AppSetting, val label: Int, val description: Int? = null)

private enum class FlagGroup(val title: Int, vararg val rows: Flag) {
    Appearance(R.string.appearance, Flag(AppSetting.MATERIAL, R.string.use_material3e)),
    Widget(R.string.widget, Flag(AppSetting.PHONE_BATTERY, R.string.show_phone_battery_in_widget, R.string.show_phone_battery_in_widget_description)),
    Popups(R.string.popup_animations,
        Flag(AppSetting.BOTTOM_POPUP, R.string.show_bottom_sheet_popup, R.string.show_bottom_sheet_popup_description),
        Flag(AppSetting.ISLAND_POPUP, R.string.show_island_popup, R.string.show_island_popup_description)),
    Conversation(R.string.conversational_awareness,
        Flag(AppSetting.PAUSE_CONVERSATION, R.string.conversational_awareness_pause_music, R.string.conversational_awareness_pause_music_description),
        Flag(AppSetting.RELATIVE_VOLUME, R.string.relative_conversational_awareness_volume, R.string.relative_conversational_awareness_volume_description)),
    EarDetection(R.string.ear_detection,
        Flag(AppSetting.DISCONNECT_UNWORN, R.string.disconnect_when_not_wearing, R.string.disconnect_when_not_wearing_description)),
    TakeoverAirPods(R.string.takeover_airpods_state,
        Flag(AppSetting.TAKEOVER_DISCONNECTED, R.string.takeover_disconnected, R.string.takeover_disconnected_desc),
        Flag(AppSetting.TAKEOVER_IDLE, R.string.takeover_idle, R.string.takeover_idle_desc),
        Flag(AppSetting.TAKEOVER_MUSIC, R.string.takeover_music, R.string.takeover_music_desc),
        Flag(AppSetting.TAKEOVER_CALL, R.string.takeover_call, R.string.takeover_call_desc)),
    TakeoverPhone(R.string.takeover_phone_state,
        Flag(AppSetting.TAKEOVER_RINGING, R.string.takeover_ringing_call, R.string.takeover_ringing_call_desc),
        Flag(AppSetting.TAKEOVER_MEDIA, R.string.takeover_media_start, R.string.takeover_media_start_desc)),
    Advanced(R.string.advanced_options, Flag(AppSetting.ALTERNATE_HEAD, R.string.use_alternate_head_tracking_packets,
        R.string.use_alternate_head_tracking_packets_description))
}

@Composable
private fun LocalSettingsStatus(failed: Boolean, retry: () -> Unit) {
    Text(stringResource(if (failed) R.string.local_settings_error else R.string.local_settings_loading),
        color = if (failed) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface)
    if (failed) TextButton(onClick = retry) { Text(stringResource(R.string.startup_settings_retry)) }
}

@Composable
private fun XposedOptions(state: AppSettingsUiState, viewModel: AppSettingsViewModel) {
    val context = LocalContext.current
    val restart = stringResource(R.string.found_offset_restart_bluetooth)
    if (!state.xposedPreferencesReady) {
        Text(stringResource(if (state.xposedPreferencesError) R.string.xposed_preferences_unavailable else R.string.xposed_preferences_loading))
        if (state.xposedPreferencesError) TextButton(onClick = viewModel::refreshXposedPreferences) {
            Text(stringResource(R.string.retry_xposed_preferences))
        }
    }
    @Composable fun Option(label: String, description: Int, checked: Boolean, write: (Boolean) -> Boolean) {
        StyledToggle(label = label, description = stringResource(description), checked = checked,
            enabled = state.xposedPreferencesReady, onCheckedChange = {
                if (write(it)) Toast.makeText(context, restart, Toast.LENGTH_SHORT).show()
            })
    }
    Option("${stringResource(R.string.act_as_an_apple_device)} (${stringResource(R.string.requires_xposed)})",
        R.string.apple_identity_model_description, state.vendorIdHook, viewModel::setVendorIdHook)
    if (Build.VERSION.SDK_INT >= 37) {
        Option(stringResource(R.string.force_legacy_l2cap_workaround), R.string.force_legacy_l2cap_workaround_description,
            state.forceLegacyL2capWorkaround, viewModel::setForceLegacyL2capWorkaround)
    }
}

@Composable
private fun FormDialog(title: Int, confirm: Int, dismiss: () -> Unit, submit: () -> Unit,
    enabled: Boolean = true, content: @Composable ColumnScope.() -> Unit) {
    AlertDialog(
        onDismissRequest = dismiss, title = { Text(stringResource(title)) },
        text = { Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp), content = content) },
        confirmButton = { TextButton(onClick = submit, enabled = enabled) { Text(stringResource(confirm)) } },
        dismissButton = { TextButton(onClick = dismiss) { Text(stringResource(android.R.string.cancel)) } }
    )
}

@Composable
private fun CameraPackageDialog(state: AppSettingsUiState, viewModel: AppSettingsViewModel) {
    val context = LocalContext.current
    val success = stringResource(R.string.custom_camera_package_set_success)
    FormDialog(R.string.set_custom_camera_package, R.string.camera_save_package, { viewModel.setShowCameraDialog(false) }, {
        viewModel.saveCameraPackage()
        Toast.makeText(context, success, Toast.LENGTH_SHORT).show()
    }) {
        Text(stringResource(R.string.enter_custom_camera_package))
        OutlinedTextField(
            value = state.cameraPackageValue, onValueChange = {
                viewModel.setCameraPackageValue(it)
                viewModel.setCameraPackageError(null)
            }, label = { Text(stringResource(R.string.custom_camera_package)) }, modifier = Modifier.fillMaxWidth(),
            isError = state.cameraPackageError != null,
            supportingText = state.cameraPackageError?.let { { Text(it) } },
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.None, keyboardType = KeyboardType.Ascii)
        )
    }
}

private class ContactDraft {
    var open by mutableStateOf(false)
    val subject = TextFieldState()
    val issue = TextFieldState()
}

@Composable
private fun ContactSection(draft: ContactDraft) {
    val subject = draft.subject
    val issue = draft.issue
    val context = LocalContext.current
    StyledList(title = stringResource(R.string.contact)) {
        InfoRow(R.string.email) { draft.open = true }
        InfoRow(R.string.discord) { context.startActivity(Intent(Intent.ACTION_VIEW, "https://discord.gg/Ts4wupXcmc".toUri())) }
        InfoRow(R.string.github_issues) { context.openBugReport() }
    }
    if (draft.open) {
        FormDialog(R.string.describe_your_issue, R.string.email, { draft.open = false }, {
            draft.open = false
            context.composeSupportEmail("contact@kavish.xyz", "LibrePods: ${subject.text}", "${issue.text}\n\n${supportDetails()}")
            subject.clearText()
            issue.clearText()
        }, enabled = subject.text.isNotEmpty() && issue.text.isNotEmpty()) {
            OutlinedTextField(subject, Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.subject)) },
                lineLimits = TextFieldLineLimits.SingleLine)
            OutlinedTextField(issue, Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.describe_your_issue)) },
                lineLimits = TextFieldLineLimits.MultiLine(minHeightInLines = 3))
        }
    }
}

private fun Context.openBugReport() {
    val uri = "https://github.com/kavishdevar/librepods/issues/new".toUri().buildUpon()
        .appendQueryParameter("template", "01-bug-report-android.yml")
        .appendQueryParameter("app-source", if (BuildConfig.PLAY_BUILD) "Play" else "GitHub")
        .appendQueryParameter("app-version", "v${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})")
        .appendQueryParameter("device", "${Build.MANUFACTURER} ${Build.MODEL}")
        .appendQueryParameter("android-version", "${Build.ID} (${Build.DISPLAY})")
        .build()
    startActivity(Intent(Intent.ACTION_VIEW, uri))
}

private fun supportDetails(): String {
    return listOf(
        "----------", "Phone details:", "MANUFACTURER: ${Build.MANUFACTURER}",
        "MODEL: ${Build.MODEL} (${Build.PRODUCT})", "DISPLAY_VERSION: ${Build.DISPLAY}",
        "ID: ${Build.ID} (SDK ${Build.VERSION.SDK_INT_FULL})", "Xposed enabled/active: ${XposedState.isAvailable}/${XposedState.bluetoothScopeEnabled}",
        "", "App details:", "VERSION: ${BuildConfig.VERSION_NAME}", "VERSION_CODE: ${BuildConfig.VERSION_CODE}",
        "FLAVOR: ${BuildConfig.FLAVOR}", "BUILD_TYPE: ${BuildConfig.BUILD_TYPE}"
    ).joinToString("\n")
}
