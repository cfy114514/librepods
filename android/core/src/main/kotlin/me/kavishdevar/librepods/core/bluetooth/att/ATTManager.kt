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

package me.kavishdevar.librepods.core.bluetooth.att

import android.os.ParcelUuid
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import me.kavishdevar.librepods.core.devices.AppleDevice
import me.kavishdevar.librepods.core.devices.ConnectionState

/** Read on demand. A permanent ATT connection can cause some models to drop AACP. */
class ATTManager internal constructor(private val device: AppleDevice) {
    private val requests = Mutex()
    internal val busy get() = requests.isLocked
    private val transport = AttExchange {
        val socket = device.createSocket(ParcelUuid.fromString("00000000-0000-0000-0000-000000000000"), 31)
        object : AttChannel {
            override fun connect() = socket.connect()
            override fun send(request: ByteArray) {
                socket.outputStream.write(request)
                socket.outputStream.flush()
            }
            override fun receive(buffer: ByteArray): Int = socket.inputStream.read(buffer)
            override fun close() = socket.close()
        }
    }

    internal fun disconnect() = transport.disconnect()

    suspend fun request(
        handle: ATTHandle,
        expected: AttReading?,
        update: ByteArray?,
        allowed: () -> Boolean
    ): Boolean {
        val owner = device.aacp.sessionId
        fun current() = owner == device.aacp.sessionId &&
            device.connectionState.value == ConnectionState.CONNECTED &&
            handle.supportedBy(device.metadata.value.model)

        if (!current() || (update != null && expected?.status != AttStatus.READY)) return false
        val payload = update?.copyOf()
        return requests.withLock {
            if (!current() || device.state.value.characteristics[handle] !== expected) return@withLock false
            val pending = if (payload != null) AttReading(AttStatus.SAVING, expected?.bytes())
                else AttReading(AttStatus.READING)
            fun publish(previous: AttReading?, next: AttReading) {
                device.updateState {
                    if (!current() || it.characteristics[handle] !== previous) it
                    else it.copy(characteristics = it.characteristics + (handle to next))
                }
            }
            publish(expected, pending)
            var result = AttReading(if (payload == null) AttStatus.UNAVAILABLE else AttStatus.UNVERIFIED)
            try {
                result = transport.exchange(handle, expected?.bytes(), payload) { current() && allowed() }
                current() && result.status == AttStatus.READY
            } finally {
                publish(pending, result)
            }
        }
    }
}
