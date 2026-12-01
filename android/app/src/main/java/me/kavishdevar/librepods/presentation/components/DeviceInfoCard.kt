package me.kavishdevar.librepods.presentation.components

import android.os.Build
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import me.kavishdevar.librepods.R
import me.kavishdevar.librepods.utils.XposedState

@Composable
fun DeviceInfoCard() {
    StyledList(title = stringResource(R.string.device_info)) {
        InfoRow(R.string.manufacturer, Build.MANUFACTURER)
        InfoRow(R.string.model_number, Build.MODEL)
        InfoRow(R.string.build_id, Build.DISPLAY)
        InfoRow(R.string.version, "${Build.ID} (${Build.VERSION.SDK_INT_FULL})")
        InfoRow(R.string.xposed_available, yesNo(XposedState.isAvailable))
        InfoRow(R.string.app_enabled_in_xposed, yesNo(XposedState.bluetoothScopeEnabled))
    }
}

@Composable
private fun yesNo(value: Boolean) = stringResource(if (value) R.string.yes else R.string.no)
