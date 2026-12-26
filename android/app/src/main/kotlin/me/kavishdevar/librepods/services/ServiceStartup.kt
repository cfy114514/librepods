package me.kavishdevar.librepods.services

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.util.Log
import me.kavishdevar.librepods.LibrePodsApplication
import me.kavishdevar.librepods.repository.LoadStatus

internal val requiredBluetoothPermissions = listOf(
    Manifest.permission.BLUETOOTH_CONNECT,
    Manifest.permission.BLUETOOTH_SCAN
)

internal fun Context.hasBluetoothAccess() = requiredBluetoothPermissions.all {
    checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED
}

internal val callGesturePermissions = listOf(
    Manifest.permission.READ_PHONE_STATE,
    Manifest.permission.ANSWER_PHONE_CALLS
)

internal fun Context.canControlCalls() = callGesturePermissions.all {
    checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED
}

/** Check again at each entry point. A package update can arrive before onboarding or after revocation. */
internal fun Context.startAccessoryService(): Boolean {
    val app = applicationContext as LibrePodsApplication
    if (app.appDataRepository.status.value != LoadStatus.READY ||
        !app.appDataRepository.state.value.hasCompletedOnboarding || !hasBluetoothAccess()) return false
    if (app.activeService.value != null) return true
    return try {
        startForegroundService(Intent(this, LibrePodsService::class.java)) != null
    } catch (e: RuntimeException) {
        Log.w("ServiceStartup", "Cannot start Bluetooth service", e)
        false
    }
}
