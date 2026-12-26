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

package me.kavishdevar.librepods.utils

import android.content.SharedPreferences
import android.os.Build
import androidx.core.content.edit
import me.kavishdevar.librepods.BuildConfig

private const val COMPATIBILITY_OVERRIDE = "bypass_device_check.v2"

internal fun androidSdkLabel(): String {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.BAKLAVA) return Build.VERSION.SDK_INT.toString()
    return "${Build.VERSION.SDK_INT}.${Build.getMinorSdkVersion(Build.VERSION.SDK_INT_FULL)}"
}

internal fun isCompatibleDevice(): Boolean =
    XposedState.bluetoothScopeEnabled || supportsDirectBluetooth(Build.VERSION.SDK_INT, Build.MANUFACTURER, Build.ID)

// Keep the Android 16 allowlist in sync with the compatibility page. Device
// support is a platform check, independent of any saved FOSS override.
internal fun supportsDirectBluetooth(sdk: Int, manufacturer: String, buildId: String): Boolean {
    if (sdk >= 37) return true
    if (sdk != 36) return false
    return when (manufacturer.lowercase()) {
        "google" -> buildId.startsWith("CP1A")
        "oneplus", "oppo", "realme" -> true
        else -> false
    }
}

// A saved FOSS choice must never change the result of the platform check or enable a Play override.
internal fun hasCompatibilityOverride(preferences: SharedPreferences): Boolean =
    !BuildConfig.PLAY_BUILD && preferences.all[COMPATIBILITY_OVERRIDE] == true

internal fun setCompatibilityOverride(preferences: SharedPreferences, enabled: Boolean) {
    preferences.edit {
        if (enabled && !BuildConfig.PLAY_BUILD) putBoolean(COMPATIBILITY_OVERRIDE, true)
        else remove(COMPATIBILITY_OVERRIDE)
    }
}
