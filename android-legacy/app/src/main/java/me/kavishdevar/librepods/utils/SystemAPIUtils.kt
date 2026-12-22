package me.kavishdevar.librepods.utils

import android.bluetooth.BluetoothDevice
import android.util.Log

object SystemApisUtils {

    const val DEVICE_TYPE_UNTETHERED_HEADSET = "Untethered Headset"
    const val METADATA_MANUFACTURER_NAME = 0
    const val METADATA_MODEL_NAME = 1
    const val METADATA_COMPANION_APP = 4
    const val METADATA_MAIN_ICON = 5
    const val METADATA_DEVICE_TYPE = 17

    // Android's metadata IDs for each part of an untethered headset.
    internal enum class HeadsetPart(val icon: Int, val level: Int, val charging: Int, val threshold: Int) {
        LEFT(7, 10, 13, 21),
        RIGHT(8, 11, 14, 22),
        CASE(9, 12, 15, 23),
    }

    internal val writableMetadataKeys = buildSet {
        addAll(listOf(METADATA_MANUFACTURER_NAME, METADATA_MODEL_NAME, METADATA_COMPANION_APP,
            METADATA_MAIN_ICON, METADATA_DEVICE_TYPE))
        for (part in HeadsetPart.entries) {
            add(part.icon)
            add(part.level)
            add(part.charging)
            add(part.threshold)
        }
    }

    /**
     * Helper method to set metadata using HiddenApiBypass
     */
    fun setMetadata(device: BluetoothDevice, key: Int, value: ByteArray): Boolean {
        return try {
            val method = BluetoothDevice::class.java.getMethod(
                "setMetadata",
                Int::class.java,
                ByteArray::class.java
            )
            method.invoke(device, key, value) as Boolean
        } catch (e: Exception) {
            Log.w("SystemApisUtils", "Failed to set metadata for key $key: ${e.message}")
            false
        }
    }
}
