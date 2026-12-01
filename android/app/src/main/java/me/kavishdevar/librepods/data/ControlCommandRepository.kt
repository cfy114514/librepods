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

import me.kavishdevar.librepods.bluetooth.AACPManager
import me.kavishdevar.librepods.bluetooth.AACPManager.Companion.ControlCommandIdentifiers

class ControlCommandRepository(private val aacpManager: AACPManager) {
    fun getValue(identifier: ControlCommandIdentifiers): ByteArray? =
        aacpManager.getControlCommandStatus(identifier)?.value

    fun setValue(id: ControlCommandIdentifiers, value: ByteArray) {
        aacpManager.sendControlCommand(id.value, value)
    }

    fun observe(identifier: ControlCommandIdentifiers, onChange: (ByteArray) -> Unit): AACPManager.ControlCommandListener {
        val listener = AACPManager.ControlCommandListener { onChange(it.value) }
        aacpManager.registerControlCommandListener(identifier, listener)
        return listener
    }

    fun remove(identifier: ControlCommandIdentifiers, listener: AACPManager.ControlCommandListener) =
        aacpManager.unregisterControlCommandListener(identifier, listener)

    fun getMap(): Map<ControlCommandIdentifiers, ByteArray> =
        aacpManager.getControlCommandStatusSnapshot().associate { it.identifier to it.value }
}

/** Keep observer registration order stable across service bindings. */
internal val observedDeviceControls = listOf(
    ControlCommandIdentifiers.MIC_MODE,
    ControlCommandIdentifiers.DOUBLE_CLICK_INTERVAL,
    ControlCommandIdentifiers.CLICK_HOLD_INTERVAL,
    ControlCommandIdentifiers.LISTENING_MODE_CONFIGS,
    ControlCommandIdentifiers.ONE_BUD_ANC_MODE,
    ControlCommandIdentifiers.LISTENING_MODE,
    ControlCommandIdentifiers.AUTO_ANSWER_MODE,
    ControlCommandIdentifiers.CHIME_VOLUME,
    ControlCommandIdentifiers.VOLUME_SWIPE_INTERVAL,
    ControlCommandIdentifiers.CALL_MANAGEMENT_CONFIG,
    ControlCommandIdentifiers.VOLUME_SWIPE_MODE,
    ControlCommandIdentifiers.ADAPTIVE_VOLUME_CONFIG,
    ControlCommandIdentifiers.CONVERSATION_DETECT_CONFIG,
    ControlCommandIdentifiers.HEARING_AID,
    ControlCommandIdentifiers.AUTO_ANC_STRENGTH,
    ControlCommandIdentifiers.HPS_GAIN_SWIPE,
    ControlCommandIdentifiers.HEARING_ASSIST_CONFIG,
    ControlCommandIdentifiers.ALLOW_OFF_OPTION,
    ControlCommandIdentifiers.STEM_CONFIG,
    ControlCommandIdentifiers.SLEEP_DETECTION_CONFIG,
    ControlCommandIdentifiers.ALLOW_AUTO_CONNECT,
    ControlCommandIdentifiers.EAR_DETECTION_CONFIG,
    ControlCommandIdentifiers.AUTOMATIC_CONNECTION_CONFIG,
    ControlCommandIdentifiers.OWNS_CONNECTION,
    ControlCommandIdentifiers.PPE_TOGGLE_CONFIG,
    ControlCommandIdentifiers.DYNAMIC_END_OF_CHARGE
)
