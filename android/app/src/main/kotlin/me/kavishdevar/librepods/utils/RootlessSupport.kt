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

internal fun isCompatibleDevice(): Boolean {
    if (XposedState.bluetoothScopeEnabled || Build.VERSION.SDK_INT >= 37) return true

    val isPixel = Build.MANUFACTURER.lowercase() == "google"
    val isOppoFamily = Build.MANUFACTURER.lowercase() in listOf("oneplus", "oppo", "realme")

    if (isPixel && Build.VERSION.SDK_INT == 36) {
        return Build.ID.startsWith("CP1A")
    } else if (isOppoFamily) {
        return Build.VERSION.SDK_INT >= 36
    }
    return false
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
