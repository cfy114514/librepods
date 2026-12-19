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

package me.kavishdevar.librepods.presentation.components

import android.os.Build
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import me.kavishdevar.librepods.BuildConfig
import me.kavishdevar.librepods.R
import me.kavishdevar.librepods.utils.XposedState

@Composable
internal fun AppAndDeviceInfoCards(
    navigateToReleaseNotesScreen: (() -> Unit)? = null,
) {
    StyledList(title = stringResource(R.string.device_info)) {
        InfoRow(R.string.manufacturer, Build.MANUFACTURER)
        InfoRow(R.string.model_number, Build.MODEL)
        InfoRow(R.string.build_id, Build.DISPLAY)
        InfoRow(R.string.version, "${Build.ID} (${Build.VERSION.SDK_INT_FULL})")
        InfoRow(R.string.xposed_available, yesNo(XposedState.isAvailable))
        InfoRow(R.string.app_enabled_in_xposed, yesNo(XposedState.bluetoothScopeEnabled))
    }
    StyledList(title = stringResource(R.string.about)) {
        InfoRow(R.string.version, BuildConfig.VERSION_NAME, navigateToReleaseNotesScreen)
        InfoRow(R.string.version_code, BuildConfig.VERSION_CODE.toString())
        InfoRow(R.string.flavor, BuildConfig.FLAVOR)
        InfoRow(R.string.build_type, BuildConfig.BUILD_TYPE)
    }
}

@Composable
private fun yesNo(value: Boolean) = stringResource(if (value) R.string.yes else R.string.no)

@Composable
internal fun StyledListScope.InfoRow(label: Int, value: String? = null, onClick: (() -> Unit)? = null) {
    StyledListItem(name = stringResource(label), description = value, onClick = onClick)
}
