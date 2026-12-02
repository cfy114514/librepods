package me.kavishdevar.librepods.data

import me.kavishdevar.librepods.bluetooth.AACPManager

/**
 * Records the decoded wire readings for the connection captured by the socket reader.
 * A session requires the complete three-slot notification and its original receipt time.
 */
internal fun recordBatterySessionPacket(
    connection: BatterySessionRepository.Connection?,
    packet: ByteArray,
    readings: List<Battery>,
    receivedAtElapsedMs: Long
): Boolean {
    if (connection == null || readings.size != 3 || packet.size != 22 || !AACPManager.hasExpectedHeader(packet) ||
        packet[4] != AACPManager.Companion.Opcodes.BATTERY_INFO || packet[5] != 0.toByte() ||
        packet[6] != 3.toByte()) return false
    return connection.recordReceived(readings, receivedAtElapsedMs)
}
