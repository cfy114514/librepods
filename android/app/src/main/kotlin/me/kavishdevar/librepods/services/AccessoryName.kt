package me.kavishdevar.librepods.services

import android.annotation.SuppressLint
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import me.kavishdevar.librepods.core.devices.AppleDevice
import me.kavishdevar.librepods.core.devices.AppleMetadata

/** Read Android's alias only if Room didn't supply a usable device name. */
@SuppressLint("MissingPermission")
internal suspend fun AppleDevice.restoredMetadata(saved: AppleMetadata?): AppleMetadata {
    if (saved != null && saved.name.isNotBlank()) return saved
    val fallback = withContext(Dispatchers.IO) {
        if (!context.hasBluetoothAccess()) return@withContext null
        val alias = try {
            bluetoothDevice.alias
        } catch (_: SecurityException) {
            return@withContext null
        } catch (_: RuntimeException) {
            null
        }
        alias?.takeIf(String::isNotBlank) ?: try {
            bluetoothDevice.name?.takeIf(String::isNotBlank)
        } catch (_: RuntimeException) {
            null
        }
    }
    return (saved ?: AppleMetadata()).copy(name = fallback ?: "AirPods")
}
