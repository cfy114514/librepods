package me.kavishdevar.librepods.services

import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothStatusCodes
import android.companion.CompanionDeviceManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.annotation.RequiresApi
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import me.kavishdevar.librepods.core.bluetooth.MacAddress
import java.util.Locale

internal fun Context.audioControlManager(): CompanionDeviceManager? =
    if (Build.VERSION.SDK_INT >= 37 &&
        packageManager.hasSystemFeature(PackageManager.FEATURE_COMPANION_DEVICE_SETUP)
    ) getSystemService(CompanionDeviceManager::class.java) else null

@RequiresApi(37)
internal fun CompanionDeviceManager.controlledAddresses(): Set<MacAddress> =
    myAssociations.mapNotNullTo(mutableSetOf()) { entry ->
        if (entry.isSelfManaged) null
        else entry.deviceMacAddress?.let { MacAddress(it.toString().uppercase(Locale.ROOT)) }
    }

internal suspend fun Context.audioControls(): Set<MacAddress> = withContext(Dispatchers.IO) {
    if (Build.VERSION.SDK_INT < 37 || !hasBluetoothAccess()) return@withContext emptySet()
    try {
        audioControlManager()?.controlledAddresses().orEmpty()
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: RuntimeException) {
        emptySet()
    }
}

internal enum class AudioRequest { Accepted, Rejected, Revoked, Obsolete }

/**
 * UI visibility is just a hint. Check the exact association, bond and owner again at the binder call.
 * Android accepts a CDM association in place of BLUETOOTH_PRIVILEGED on this conditional API.
 */
@SuppressLint("MissingPermission")
internal suspend fun Context.connectAudio(peer: BluetoothDevice, current: () -> Boolean): AudioRequest =
    withContext(Dispatchers.IO) {
        if (Build.VERSION.SDK_INT < 37 || !hasBluetoothAccess()) return@withContext AudioRequest.Revoked
        try {
            val address = MacAddress(peer.address.uppercase(Locale.ROOT))
            if (address !in audioControlManager()?.controlledAddresses().orEmpty() ||
                peer.bondState != BluetoothDevice.BOND_BONDED) return@withContext AudioRequest.Revoked
            currentCoroutineContext().ensureActive()
            if (!current()) return@withContext AudioRequest.Obsolete
            when (peer.connect()) {
                BluetoothStatusCodes.SUCCESS -> AudioRequest.Accepted
                BluetoothStatusCodes.ERROR_DEVICE_NOT_BONDED,
                BluetoothStatusCodes.ERROR_MISSING_BLUETOOTH_CONNECT_PERMISSION -> AudioRequest.Revoked
                else -> AudioRequest.Rejected
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: SecurityException) {
            AudioRequest.Revoked
        } catch (_: RuntimeException) {
            AudioRequest.Rejected
        }
    }
