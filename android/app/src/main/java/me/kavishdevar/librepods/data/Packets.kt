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

private fun ByteArray.matchesNotification(length: Int, opcode: Byte): Boolean =
    size == length && this[0] == 4.toByte() && this[1] == 0.toByte() &&
        this[2] == 4.toByte() && this[3] == 0.toByte() && this[4] == opcode && this[5] == 0.toByte()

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
        var status: Int = 1
            private set

        fun isANCData(data: ByteArray): Boolean = data.matchesNotification(11, 0x09) && data[6] == 0x0d.toByte()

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
        private val packetReadings = IntArray(3 * 3)
        // Publish all three components in display order after each complete update.
        private val readings = Array(batteryComponents.size) { Battery(batteryComponents[it], 0, BatteryStatus.DISCONNECTED) }
        @Volatile private var snapshot = java.util.List.copyOf(readings.asList())

        fun isBatteryData(data: ByteArray): Boolean = data.matchesNotification(22, 0x04)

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
            publishSnapshot()
        }

        private fun updateDirect(component: Int, level: Int, charging: Boolean) {
            update(component, level) {
                Battery(component, level, if (charging) BatteryStatus.CHARGING else BatteryStatus.NOT_CHARGING)
            }
        }

        private inline fun update(component: Int, level: Int, valid: () -> Battery) {
            val index = batteryComponents.indexOf(component)
            if (index < 0) return
            if (level in 0..100) readings[index] = valid() else invalidate(index)
        }

        private fun invalidate(index: Int) {
            val reading = readings[index]
            if (reading.status != BatteryStatus.DISCONNECTED) readings[index] = reading.copy(status = BatteryStatus.DISCONNECTED)
        }

        private fun publishSnapshot() {
            val previous = snapshot
            if (readings.indices.any { readings[it] != previous[it] }) {
                snapshot = java.util.List.copyOf(readings.asList())
            }
        }

        fun setBattery(data: ByteArray) {
            updateFromPacket(data)
        }

        /** Atomically update live state and return the original readings for history. */
        @Synchronized internal fun updateFromPacket(data: ByteArray): List<Battery> {
            if (!NativeAacp.decodeBatteryReadings(data, packetReadings)) return emptyList()
            val received = List(3) { index ->
                val offset = index * 3
                val reading = Battery(packetReadings[offset], packetReadings[offset + 1], packetReadings[offset + 2])
                update(reading.component, reading.level) { reading }
                reading
            }
            publishSnapshot()
            return received
        }

        /** Retain the last valid percentages for history consumers. */
        @Synchronized fun invalidate() {
            for (index in readings.indices) invalidate(index)
            publishSnapshot()
        }

        fun getBattery(): List<Battery> = snapshot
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
