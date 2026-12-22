package me.kavishdevar.librepods.services

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.util.Log
import me.kavishdevar.librepods.LibrePodsApplication
import me.kavishdevar.librepods.repository.LoadStatus

internal fun Context.hasBluetoothAccess() =
    checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED &&
        checkSelfPermission(Manifest.permission.BLUETOOTH_SCAN) == PackageManager.PERMISSION_GRANTED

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
