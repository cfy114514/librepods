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

package me.kavishdevar.librepods.data

import android.os.Parcelable
import android.util.Log
import kotlinx.parcelize.Parcelize
import me.kavishdevar.librepods.R
import me.kavishdevar.librepods.bluetooth.EarDetectionReading
import me.kavishdevar.librepods.bluetooth.NativeAacp

enum class Enums(val value: ByteArray) {
    NOISE_CANCELLATION(byteArrayOf(0x0d)),
    PREFIX(byteArrayOf(0x04, 0x00, 0x04, 0x00)),
    SETTINGS(byteArrayOf(0x09, 0x00)),
    NOISE_CANCELLATION_PREFIX(PREFIX.value + SETTINGS.value + NOISE_CANCELLATION.value),
    CONVERSATION_AWARENESS_RECEIVE_PREFIX(PREFIX.value + byteArrayOf(0x4b, 0x00, 0x02, 0x00)),
}

object BatteryComponent {
    const val LEFT = 4
    const val RIGHT = 2
    const val CASE = 8
}

object BatteryStatus {
    const val CHARGING = 1
    const val NOT_CHARGING = 2
    const val DISCONNECTED = 4
    const val OPTIMIZED_CHARGING = 5
}

@Parcelize
data class Battery(val component: Int, val level: Int, val status: Int) : Parcelable {
    fun getComponentName(): String? {
        return when (component) {
            BatteryComponent.LEFT -> "LEFT"
            BatteryComponent.RIGHT -> "RIGHT"
            BatteryComponent.CASE -> "CASE"
            else -> null
        }
    }

    fun getStatusName(): String? {
        return when (status) {
            BatteryStatus.CHARGING -> "CHARGING"
            BatteryStatus.NOT_CHARGING -> "NOT_CHARGING"
            BatteryStatus.DISCONNECTED -> "DISCONNECTED"
            BatteryStatus.OPTIMIZED_CHARGING -> "OPTIMIZED_CHARGING"
            else -> null
        }
    }
}

enum class NoiseControlMode(val englishLabel: String, val labelRes: Int, val iconRes: Int, val descriptionRes: Int) {
    OFF("Off", R.string.off, R.drawable.noise_cancellation, R.string.listening_mode_off_description),
    NOISE_CANCELLATION("Noise Cancellation", R.string.noise_cancellation, R.drawable.noise_cancellation,
        R.string.listening_mode_noise_cancellation_description),
    TRANSPARENCY("Transparency", R.string.transparency, R.drawable.transparency, R.string.listening_mode_transparency_description),
    ADAPTIVE("Adaptive", R.string.adaptive, R.drawable.adaptive, R.string.listening_mode_adaptive_description);

    val wireValue: Int get() = ordinal + 1
    val bit: Int get() = 1 shl ordinal

    companion object {
        internal val displayOrder = listOf(OFF, TRANSPARENCY, ADAPTIVE, NOISE_CANCELLATION)
        fun fromWire(value: Int): NoiseControlMode? = entries.getOrNull(value - 1)
    }
}

internal fun ByteArray.hasPrefix(prefix: ByteArray): Boolean =
    size >= prefix.size && prefix.indices.all { this[it] == prefix[it] }

class AirPodsNotifications {
    companion object {
        const val AIRPODS_CONNECTED = "me.kavishdevar.librepods.AIRPODS_CONNECTED"
        const val AIRPODS_L2CAP_CONNECTED = "me.kavishdevar.librepods.AIRPODS_CONNECTED"
        const val AIRPODS_ATT_CONNECTED = "me.kavishdevar.librepods.AIRPODS_ATT_CONNECTED"
        const val AIRPODS_DATA = "me.kavishdevar.librepods.AIRPODS_DATA"
        const val EAR_DETECTION_DATA = "me.kavishdevar.librepods.EAR_DETECTION_DATA"
        const val ANC_DATA = "me.kavishdevar.librepods.ANC_DATA"
        const val BATTERY_DATA = "me.kavishdevar.librepods.BATTERY_DATA"
        const val CA_DATA = "me.kavishdevar.librepods.CA_DATA"
        const val AIRPODS_DISCONNECTED = "me.kavishdevar.librepods.AIRPODS_DISCONNECTED"
        const val AIRPODS_CONNECTION_DETECTED = "me.kavishdevar.librepods.AIRPODS_CONNECTION_DETECTED"
        const val DISCONNECT_RECEIVERS = "me.kavishdevar.librepods.DISCONNECT_RECEIVERS"
        const val EQ_DATA = "me.kavishdevar.librepods.HEADPHONE_ACCOMMODATION"
        const val AIRPODS_INFORMATION_UPDATED = "me.kavishdevar.librepods.AIRPODS_INFORMATION_UPDATED"
    }

    class EarDetection {
        var status: List<Byte> = listOf(0x01, 0x01)

        fun setStatus(data: ByteArray) = updateStatus(NativeAacp.readEarDetection(data))

        internal fun updateStatus(reading: EarDetectionReading) {
            if (reading.hasStandardStatus) status = listOf(reading.left, reading.right)
        }

        fun isEarDetectionData(data: ByteArray): Boolean = NativeAacp.readEarDetection(data).hasStandardStatus
    }

    class ANC {
        private val notificationPrefix = Enums.NOISE_CANCELLATION_PREFIX.value

        var status: Int = 1
            private set

        fun isANCData(data: ByteArray): Boolean = data.size == 11 && data.hasPrefix(notificationPrefix)

        fun setStatus(data: ByteArray) {
            when (data.size) {
                11 -> status = data[7].toInt()
                1, 4 -> status = data[0].toInt()
                else -> Log.d("ANC", "Invalid ANC data size: ${data.size}")
            }
        }

        val name: String get() = when (val mode = NoiseControlMode.fromWire(status)) {
            NoiseControlMode.NOISE_CANCELLATION -> "ON"
            null -> "UNKNOWN"
            else -> mode.name
        }
    }

    class BatteryNotification {
        private val notificationPrefix = byteArrayOf(0x04, 0x00, 0x04, 0x00, 0x04, 0x00)
        // Insertion order is the public widget and history order, regardless of packet order.
        private val readings = batteryComponents
            .associateWith { Battery(it, 0, BatteryStatus.DISCONNECTED) }.toMutableMap()

        fun isBatteryData(data: ByteArray): Boolean = data.size == 22 && data.hasPrefix(notificationPrefix)

        @Synchronized fun setBatteryDirect(
            leftLevel: Int,
            leftCharging: Boolean,
            rightLevel: Int,
            rightCharging: Boolean,
            caseLevel: Int,
            caseCharging: Boolean
        ) {
            updateDirect(BatteryComponent.LEFT, leftLevel, leftCharging)
            updateDirect(BatteryComponent.RIGHT, rightLevel, rightCharging)
            updateDirect(BatteryComponent.CASE, caseLevel, caseCharging)
        }

        private fun updateDirect(component: Int, level: Int, charging: Boolean) {
            update(component, level) {
                Battery(component, level, if (charging) BatteryStatus.CHARGING else BatteryStatus.NOT_CHARGING)
            }
        }

        private inline fun update(component: Int, level: Int, valid: () -> Battery) {
            val previous = readings[component] ?: return
            readings[component] = if (level in 0..100) valid() else previous.copy(status = BatteryStatus.DISCONNECTED)
        }

        fun setBattery(data: ByteArray) {
            updateFromPacket(data)
        }

        /** Atomically update live state and return the original readings for history. */
        @Synchronized internal fun updateFromPacket(data: ByteArray): List<Battery> {
            val decoded = NativeAacp.batteryReadings(data) ?: return emptyList()
            return decoded.map { packed ->
                val reading = Battery(packed and 0xff, (packed ushr 8) and 0xff, packed ushr 16)
                update(reading.component, reading.level) { reading }
                reading
            }
        }

        /** Retain the last valid percentages for history consumers. */
        @Synchronized fun invalidate() {
            readings.replaceAll { _, value -> value.copy(status = BatteryStatus.DISCONNECTED) }
        }

        @Synchronized fun getBattery(): List<Battery> = readings.values.toList()
    }

    class ConversationalAwarenessNotification {
        var status: Byte = 0
            private set

        fun isConversationalAwarenessData(data: ByteArray): Boolean = NativeAacp.decodeConversationAwareness(data) >= 0

        fun setData(data: ByteArray): Boolean = updateFromPacket(data) >= 0

        internal fun updateFromPacket(data: ByteArray): Int {
            val level = NativeAacp.decodeConversationAwareness(data)
            if (level >= 0) status = level.toByte()
            return level
        }
    }
}
