package me.kavishdevar.librepods.utils

import android.bluetooth.BluetoothDevice
import android.util.Log

object SystemApisUtils {

    /**
     * Device type which is used in METADATA_DEVICE_TYPE
     * Indicates this Bluetooth device is an untethered headset.
     * @hide
     */
    val BluetoothDevice.DEVICE_TYPE_UNTETHERED_HEADSET: String
        get() = "Untethered Headset"

    /**
     * Manufacturer name of this Bluetooth device
     * Data type should be {@String} as [Byte] array.
     * @hide
     */
    val BluetoothDevice.METADATA_MANUFACTURER_NAME: Int
        get() = 0

    /**
     * Model name of this Bluetooth device
     * Data type should be {@String} as [Byte] array.
     * @hide
     */
    val BluetoothDevice.METADATA_MODEL_NAME: Int
        get() = 1

    /**
     * Package name of the companion app, if any
     * Data type should be {@String} as [Byte] array.
     * @hide
     */
    val BluetoothDevice.METADATA_COMPANION_APP: Int
        get() = 4

    /**
     * URI to the main icon shown on the settings UI
     * Data type should be [Byte] array.
     * @hide
     */
    val BluetoothDevice.METADATA_MAIN_ICON: Int
        get() = 5

    /**
     * URI to icon of the left headset
     * Data type should be [Byte] array.
     * @hide
     */
    val BluetoothDevice.METADATA_UNTETHERED_LEFT_ICON: Int
        get() = 7

    /**
     * URI to icon of the right headset
     * Data type should be [Byte] array.
     * @hide
     */
    val BluetoothDevice.METADATA_UNTETHERED_RIGHT_ICON: Int
        get() = 8

    /**
     * URI to icon of the headset charging case
     * Data type should be [Byte] array.
     * @hide
     */
    val BluetoothDevice.METADATA_UNTETHERED_CASE_ICON: Int
        get() = 9

    /**
     * Battery level of left headset
     * Data type should be {@String} 0-100 as [Byte] array, otherwise
     * as invalid.
     * @hide
     */
    val BluetoothDevice.METADATA_UNTETHERED_LEFT_BATTERY: Int
        get() = 10

    /**
     * Battery level of rigth headset
     * Data type should be {@String} 0-100 as [Byte] array, otherwise
     * as invalid.
     * @hide
     */
    val BluetoothDevice.METADATA_UNTETHERED_RIGHT_BATTERY: Int
        get() = 11

    /**
     * Battery level of the headset charging case
     * Data type should be {@String} 0-100 as [Byte] array, otherwise
     * as invalid.
     * @hide
     */
    val BluetoothDevice.METADATA_UNTETHERED_CASE_BATTERY: Int
        get() = 12

    /**
     * Whether the left headset is charging
     * Data type should be {@String} as [Byte] array.
     * @hide
     */
    val BluetoothDevice.METADATA_UNTETHERED_LEFT_CHARGING: Int
        get() = 13

    /**
     * Whether the right headset is charging
     * Data type should be {@String} as [Byte] array.
     * @hide
     */
    val BluetoothDevice.METADATA_UNTETHERED_RIGHT_CHARGING: Int
        get() = 14

    /**
     * Whether the headset charging case is charging
     * Data type should be {@String} as [Byte] array.
     * @hide
     */
    val BluetoothDevice.METADATA_UNTETHERED_CASE_CHARGING: Int
        get() = 15

    /**
     * Type of the Bluetooth device, must be within the list of
     * BluetoothDevice.DEVICE_TYPE_*
     * Data type should be {@String} as [Byte] array.
     * @hide
     */
    val BluetoothDevice.METADATA_DEVICE_TYPE: Int
        get() = 17

    /**
     * The battery threshold of the left headset to show low battery icon.
     * Data type should be {@String} as [Byte] array.
     * @hide
     */
    val BluetoothDevice.METADATA_UNTETHERED_LEFT_LOW_BATTERY_THRESHOLD: Int
        get() = 21

    /**
     * The battery threshold of the right headset to show low battery icon.
     * Data type should be {@String} as [Byte] array.
     * @hide
     */
    val BluetoothDevice.METADATA_UNTETHERED_RIGHT_LOW_BATTERY_THRESHOLD: Int
        get() = 22

    /**
     * The battery threshold of the case to show low battery icon.
     * Data type should be {@String} as [Byte] array.
     * @hide
     */
    val BluetoothDevice.METADATA_UNTETHERED_CASE_LOW_BATTERY_THRESHOLD: Int
        get() = 23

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
