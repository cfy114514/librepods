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

@file:OptIn(ExperimentalEncodingApi::class)

package me.kavishdevar.librepods.bluetooth

import android.util.Log
import android.bluetooth.BluetoothSocket
import me.kavishdevar.librepods.BuildConfig
import me.kavishdevar.librepods.utils.OwnedCallbackSlot
import java.io.Closeable
import me.kavishdevar.librepods.data.Capability
import me.kavishdevar.librepods.data.CustomEq
import me.kavishdevar.librepods.data.NativeEqualizer
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.io.encoding.ExperimentalEncodingApi

/**
 * Manager class for Apple Accessory Communication Protocol (AACP)
 * This class is responsible for handling the L2CAP socket management,
 * constructing and parsing packets for communication with AirPods.
 */
class AACPManager {
    @Volatile private var listeningModes: (() -> List<Int>)? = null
    internal fun setListeningModePolicy(policy: () -> List<Int>) { listeningModes = policy }
    private val TAG = "AACPManager[${System.identityHashCode(this)}]"
    companion object {
        @Suppress("unused")
        object Opcodes {
            const val SET_FEATURE_FLAGS: Byte = 0x4D
            const val REQUEST_NOTIFICATIONS: Byte = 0x0F
            const val BATTERY_INFO: Byte = 0x04
            const val CONTROL_COMMAND: Byte = 0x09
            const val EAR_DETECTION: Byte = 0x06
            const val CONVERSATION_AWARENESS: Byte = 0x4B
            const val INFORMATION: Byte = 0x1D
            const val RENAME: Byte = 0x1A
            const val HEADTRACKING: Byte = 0x17
            const val PROXIMITY_KEYS_REQ: Byte = 0x30
            const val PROXIMITY_KEYS_RSP: Byte = 0x31
            const val STEM_PRESS: Byte = 0x19
            const val HEADPHONE_ACCOMMODATION: Byte = 0x53
            const val CONNECTED_DEVICES: Byte = 0x2E // TiPi 1
            const val AUDIO_SOURCE: Byte = 0x0E // TiPi 2
            const val SMART_ROUTING: Byte = 0x10
            const val TIPI_3: Byte = 0x0C // Don't know this one
            const val SMART_ROUTING_RESP: Byte = 0x11
            const val SEND_CONNECTED_MAC: Byte = 0x14
            const val AUDIO_SOURCE_2: Byte = 0x0C // seems redundant?
            const val CUSTOM_EQ: Byte = 0x63
        }

        private val packetHex = HexFormat { upperCase = true; bytes.byteSeparator = " " }
        private val addressHex = HexFormat { upperCase = true; bytes.byteSeparator = ":" }
        private val HEADER_BYTES = byteArrayOf(0x04, 0x00, 0x04, 0x00)

        internal fun hasExpectedHeader(packet: ByteArray): Boolean {
            if (packet.size < HEADER_BYTES.size) return false
            for (index in HEADER_BYTES.indices) {
                if (packet[index] != HEADER_BYTES[index]) return false
            }
            return true
        }

        data class ControlCommandStatus(
            val identifier: ControlCommandIdentifiers, val value: ByteArray
        ) {
            override fun equals(other: Any?): Boolean =
                other is ControlCommandStatus && identifier == other.identifier && value.contentEquals(other.value)

            override fun hashCode() = 31 * identifier.hashCode() + value.contentHashCode()
        }

        enum class ControlCommandIdentifiers(val value: Byte) {
            MIC_MODE(0x01), BUTTON_SEND_MODE(0x05), VOICE_TRIGGER(0x12), SINGLE_CLICK_MODE(0x14), DOUBLE_CLICK_MODE(
                0x15
            ),
            CLICK_HOLD_MODE(0x16), DOUBLE_CLICK_INTERVAL(0x17), CLICK_HOLD_INTERVAL(0x18), LISTENING_MODE_CONFIGS(
                0x1A
            ),
            ONE_BUD_ANC_MODE(0x1B), CROWN_ROTATION_DIRECTION(0x1C), LISTENING_MODE(0x0D), AUTO_ANSWER_MODE(
                0x1E
            ),
            CHIME_VOLUME(0x1F), VOLUME_SWIPE_INTERVAL(0x23), CALL_MANAGEMENT_CONFIG(0x24), VOLUME_SWIPE_MODE(
                0x25
            ),
            ADAPTIVE_VOLUME_CONFIG(0x26), SOFTWARE_MUTE_CONFIG(0x27), CONVERSATION_DETECT_CONFIG(
                0x28
            ),
            SSL(0x29), HEARING_AID(0x2C), AUTO_ANC_STRENGTH(0x2E), HPS_GAIN_SWIPE(0x2F), HRM_STATE(
                0x30
            ),
            IN_CASE_TONE_CONFIG(0x31), SIRI_MULTITONE_CONFIG(0x32), HEARING_ASSIST_CONFIG(0x33), ALLOW_OFF_OPTION(
                0x34
            ),
            STEM_CONFIG(0x39), SLEEP_DETECTION_CONFIG(0x35), ALLOW_AUTO_CONNECT(0x36), // not sure what this does, AUTOMATIC_CONNECTION is the only one used, but this is newer... so ¯\_(ツ)_/¯
            EAR_DETECTION_CONFIG(0x0A), AUTOMATIC_CONNECTION_CONFIG(0x20), OWNS_CONNECTION(0x06), PPE_TOGGLE_CONFIG(
                0x37
            ),
            PPE_CAP_LEVEL_CONFIG(0x38),
            DYNAMIC_END_OF_CHARGE(0x3B);

            companion object {
                private val byValue = arrayOfNulls<ControlCommandIdentifiers>(256).apply {
                    for (identifier in entries) {
                        val index = identifier.value.toInt() and 0xFF
                        if (this[index] == null) this[index] = identifier
                    }
                }
                fun fromByte(byte: Byte): ControlCommandIdentifiers? =
                    byValue[byte.toInt() and 0xFF]
            }
        }

        enum class ProximityKeyType(val value: Byte) {
            IRK(0x01), ENC_KEY(0x04);

            companion object {
                fun fromByte(byte: Byte): ProximityKeyType = entries.find { it.value == byte }
                    ?: throw IllegalArgumentException("Unknown ProximityKeyType: $byte")
            }
        }

        enum class StemPressType(val value: Byte) {
            SINGLE_PRESS(0x05), DOUBLE_PRESS(0x06), TRIPLE_PRESS(0x07), LONG_PRESS(0x08);

            companion object {
                fun fromByte(byte: Byte): StemPressType? = entries.find { it.value == byte }
            }
        }

        enum class StemPressBudType(val value: Byte) {
            LEFT(0x01), RIGHT(0x02);

            companion object {
                fun fromByte(byte: Byte): StemPressBudType? = entries.find { it.value == byte }
            }
        }

        enum class AudioSourceType(val value: Byte) {
            NONE(0x00), CALL(0x01), MEDIA(0x02);

            companion object {
                fun fromByte(byte: Byte): AudioSourceType? = entries.find { it.value == byte }
            }
        }

        data class AudioSource(
            val mac: String, val type: AudioSourceType
        )

        data class ConnectedDevice(
            val mac: String, val info1: Byte, val info2: Byte, var type: String?
        )

        data class AirPodsInformation(
            val name: String,
            val modelNumber: String,
            val manufacturer: String,
            val serialNumber: String,
            val version1: String,
            val version2: String,
            val hardwareRevision: String,
            val updaterIdentifier: String,
            val leftSerialNumber: String,
            val rightSerialNumber: String,
            val version3: String
        )
    }

    var controlCommandStatusList: MutableList<ControlCommandStatus> =
        mutableListOf<ControlCommandStatus>()
    var controlCommandListeners: MutableMap<ControlCommandIdentifiers, MutableList<ControlCommandListener>> =
        mutableMapOf()

    @Volatile private var deviceStateGeneration = 0L

    @Synchronized
    internal fun beginDeviceSession(): Long {
        resetDeviceState()
        return deviceStateGeneration
    }

    internal fun isCurrentDeviceSession(generation: Long): Boolean = generation == deviceStateGeneration
    internal fun captureDeviceSession(): Long = deviceStateGeneration

    @Volatile internal var headTrackingService: Int? = null
        private set

    @Volatile
    var owns: Boolean = false
        private set

    @Volatile
    var oldConnectedDevices: List<ConnectedDevice> = listOf()
        private set

    @Volatile
    var connectedDevices: List<ConnectedDevice> = listOf()
        private set

    @Volatile
    var audioSource: AudioSource? = null
        private set

    @Volatile private var storedEqData = FloatArray(8)
    val eqData: FloatArray
        get() = storedEqData.copyOf()

    @Volatile
    var eqOnPhone: Boolean = false
        private set

    @Volatile
    var eqOnMedia: Boolean = false
        private set

    @Volatile
    var customEq: CustomEq = CustomEq(state = 1, low = 50, mid = 50, high = 50)
        private set

    @Synchronized
    internal fun setHeadphoneEqState(
        eq: FloatArray, phone: Boolean, media: Boolean, canStore: () -> Boolean = { true }
    ): Boolean {
        require(eq.size == 8) { "EQ must be 8 floats" }
        if (!canStore()) return false
        storedEqData = eq.copyOf()
        eqOnPhone = phone
        eqOnMedia = media
        return true
    }

    internal fun parseAndStoreHeadphoneEq(packet: ByteArray, canStore: () -> Boolean = { true }): FloatArray? {
        require(packet.size == 140 && packet[6] == 0x84.toByte()) { "Invalid headphone accommodation packet" }
        // Preserve the first of the four little-endian EQ blocks; their other roles are unknown.
        val buffer = ByteBuffer.wrap(packet, 12, 32).order(ByteOrder.LITTLE_ENDIAN).asFloatBuffer()
        val receivedEq = FloatArray(8) { buffer.get(it) }
        return if (setHeadphoneEqState(receivedEq, packet[10] == 0x01.toByte(), packet[11] == 0x01.toByte(), canStore)) {
            receivedEq
        } else null
    }

    @Synchronized
    internal fun setCustomEqState(value: CustomEq, canStore: () -> Boolean = { true }): Boolean {
        if (!canStore()) return false
        customEq = value
        customEqCallbacks.dispatch { if (canStore()) it(value) }
        return true
    }

    @Synchronized
    private fun updateDeviceState(canStore: () -> Boolean, update: () -> Unit): Boolean {
        if (!canStore()) return false
        update()
        return true
    }

    private val customEqCallbacks = OwnedCallbackSlot<(CustomEq) -> Unit>()
    var customEqCallback: ((CustomEq) -> Unit)?
        get() = customEqCallbacks.get()
        set(value) { if (value == null) customEqCallbacks.clear() else customEqCallbacks.register(value) }

    fun registerCustomEqCallback(listener: (CustomEq) -> Unit): Closeable = customEqCallbacks.register(listener)

    @Synchronized
    fun getControlCommandStatus(identifier: ControlCommandIdentifiers): ControlCommandStatus? {
        return controlCommandStatusList.find { it.identifier == identifier }?.let { it.copy(value = it.value.copyOf()) }
    }

    @Synchronized
    fun getControlCommandStatusSnapshot(): List<ControlCommandStatus> =
        controlCommandStatusList.map { it.copy(value = it.value.copyOf()) }

    @Synchronized
    internal fun setControlCommandStatusValue(
        identifier: ControlCommandIdentifiers, value: ByteArray, canStore: () -> Boolean = { true }
    ): Boolean {
        if (!canStore()) return false
        val index = controlCommandStatusList.indexOfFirst { it.identifier == identifier }
        val status = ControlCommandStatus(identifier, value.copyOf())
        if (index >= 0) {
            controlCommandStatusList[index] = status
        } else {
            controlCommandStatusList.add(status)
        }

        if (identifier == ControlCommandIdentifiers.OWNS_CONNECTION) {
            owns = value.isNotEmpty() && value[0] == 0x01.toByte()
        }
        controlCommandListeners[identifier]?.toList()?.forEach { listener ->
            if (canStore()) listener.onControlCommandReceived(ControlCommand(identifier.value, value.copyOf()))
        }
        return true
    }

    internal fun parseAndStoreControlCommand(packet: ByteArray, canStore: () -> Boolean = { true }): ControlCommand? {
        val command = ControlCommand.fromByteArray(packet)
        val identifier = ControlCommandIdentifiers.fromByte(command.identifier) ?: return null
        if (!setControlCommandStatusValue(identifier, command.value, canStore)) return null
        return command
    }

    interface PacketCallback {
        fun onBatteryInfoReceived(batteryInfo: ByteArray)
        fun onEarDetectionReceived(earDetection: ByteArray)
        fun onConversationAwarenessReceived(conversationAwareness: ByteArray)
        fun onControlCommandReceived(controlCommand: ByteArray)
        fun onDeviceInformationReceived(deviceInformation: AirPodsInformation)
        fun onHeadTrackingReceived(motion: HeadTrackingMotion)
        fun onHeadTrackingServiceDiscovered() {}
        fun onUnknownPacketReceived(packet: ByteArray)
        fun onProximityKeysReceived(proximityKeys: ByteArray)
        fun onStemPressReceived(stemPress: ByteArray)
        fun onAudioSourceReceived(audioSource: ByteArray)
        fun onOwnershipChangeReceived(owns: Boolean)
        fun onConnectedDevicesReceived(connectedDevices: List<ConnectedDevice>)
        fun onOwnershipToFalseRequest(sender: String, reasonReverseTapped: Boolean)
        fun onShowNearbyUI(sender: String)
        fun onHeadphoneAccommodationReceived(eqData: FloatArray)
        fun onCustomEqReceived(customEq: CustomEq)
        fun onCapabilitiesReceived(capabilities: List<Capability>)
    }

    fun parseStemPressResponse(data: ByteArray): Pair<StemPressType, StemPressBudType> {
        if (BuildConfig.DEBUG) Log.d(TAG, "Parsing Stem Press Response: ${data.toHexString(packetHex)}")
        if (data.size != 8) {
            throw IllegalArgumentException("Data array too short to parse Stem Press Response")
        }
        if (data[4] != Opcodes.STEM_PRESS) {
            throw IllegalArgumentException("Data array does not start with STEM_PRESS opcode")
        }
        val type = StemPressType.fromByte(data[6])
            ?: throw IllegalArgumentException("Unknown Stem Press Type: ${data[5]}")
        val bud = StemPressBudType.fromByte(data[7])
            ?: throw IllegalArgumentException("Unknown Stem Press Bud Type: ${data[6]}")
        return Pair(type, bud)
    }

    fun interface ControlCommandListener {
        fun onControlCommandReceived(controlCommand: ControlCommand)
    }

    @Synchronized
    fun registerControlCommandListener(
        identifier: ControlCommandIdentifiers, callback: ControlCommandListener
    ) {
        controlCommandListeners.getOrPut(identifier) { mutableListOf() }.add(callback)
    }

    @Synchronized
    fun unregisterControlCommandListener(
        identifier: ControlCommandIdentifiers, callback: ControlCommandListener
    ) {
        controlCommandListeners[identifier]?.remove(callback)
    }

    private var callback: PacketCallback? = null

    fun setPacketCallback(callback: PacketCallback) {
        this.callback = callback
    }

    fun createDataPacket(data: ByteArray): ByteArray = HEADER_BYTES + data

    fun createControlCommandPacket(identifier: Byte, data: ByteArray): ByteArray {
        val packet = ByteArray(7)
        packet[0] = Opcodes.CONTROL_COMMAND
        packet[2] = identifier
        data.copyInto(packet, destinationOffset = 3, endIndex = minOf(4, data.size))
        return packet
    }

    fun sendDataPacket(data: ByteArray): Boolean = sendPacket(createDataPacket(data))

    fun sendControlCommand(identifier: Byte, value: ByteArray): Boolean =
        sendDataPacket(createControlCommandPacket(identifier, value))

    fun sendControlCommand(identifier: Byte, value: Byte): Boolean = sendControlCommand(identifier, byteArrayOf(value))

    fun sendControlCommand(identifier: Byte, value: Boolean): Boolean =
        sendControlCommand(identifier, if (value) 1 else 2)

    fun sendControlCommand(identifier: Byte, value: Int): Boolean = sendControlCommand(identifier, value.toByte())

    fun parseProximityKeysResponse(data: ByteArray): Map<ProximityKeyType, ByteArray> {
        require(data.size >= 7 && hasExpectedHeader(data) && data[4] == Opcodes.PROXIMITY_KEYS_RSP) {
            "Invalid proximity keys header"
        }
        val keyCount = data[6].toInt() and 0xFF
        val keys = mutableMapOf<ProximityKeyType, ByteArray>()
        var offset = 7
        repeat(keyCount) {
            // Firmware 9A348 has been reported to return only one complete key
            // with a count of two. Accept complete entries at a clean boundary;
            // a truncated entry must still fail without publishing any keys.
            if (offset == data.size && keys.isNotEmpty()) return keys
            require(data.size - offset >= 4) { "Truncated proximity key header" }
            val keyType = data[offset]
            val keyLength = data[offset + 2].toInt() and 0xFF
            offset += 4
            require(keyLength <= data.size - offset) { "Truncated proximity key value" }
            val type = ProximityKeyType.entries.find { it.value == keyType }
            if (type != null) {
                require(keyLength == 16) { "Invalid proximity key length" }
                keys[type] = data.copyOfRange(offset, offset + keyLength)
            }
            offset += keyLength
        }
        return keys
    }

    fun sendRequestProximityKeys(type: Byte): Boolean {
        Log.d(TAG, "Requesting proximity keys of type: ${type.toString(16)}")
        return sendDataPacket(createRequestProximityKeysPacket(type))
    }

    fun createRequestProximityKeysPacket(type: Byte): ByteArray {
        return byteArrayOf(Opcodes.PROXIMITY_KEYS_REQ, 0, type, 0)
    }

    @OptIn(ExperimentalStdlibApi::class)
    @JvmOverloads
    fun receivePacket(packet: ByteArray, generation: Long = deviceStateGeneration, canReceive: () -> Boolean = { true }) {
        val current = { isCurrentDeviceSession(generation) && canReceive() }
        fun receiver() = if (current()) callback else null
        if (!current()) return
        if (!hasExpectedHeader(packet)) {
            Log.w(
                TAG, "Received packet does not start with expected header: ${
                packet.toHexString(packetHex)
            }")
            return
        }
        if (packet.size < 6) {
            Log.w(
                TAG, "Received packet too short: ${packet.toHexString(packetHex)}"
            )
            return
        }

        // Validate before dispatch: several service callbacks read fixed offsets.
        // A truncated packet must not escape into the socket reader and end a session.
        if (!hasCompleteAacpPayload(packet)) {
            Log.w(TAG, "Truncated opcode ${packet[4]}: ${packet.size} bytes")
            return
        }
        try {
            when (val opcode = packet[4]) {
                Opcodes.BATTERY_INFO -> receiver()?.onBatteryInfoReceived(packet)

                Opcodes.CONTROL_COMMAND -> {
                    val controlCommand = try {
                        parseAndStoreControlCommand(packet, current) ?: return
                    } catch (e: Exception) {
                        Log.w(TAG, "Failed to parse control command: ${e.message}")
                        receiver()?.onUnknownPacketReceived(packet)
                        return
                    }
                    if (BuildConfig.DEBUG) Log.d(
                        TAG,
                        "Control command received: ${controlCommand.identifier.toHexString()} - ${
                            controlCommand.value.toHexString(packetHex)
                        }")

                    if (current() && controlCommand.identifier == ControlCommandIdentifiers.OWNS_CONNECTION.value) {
                        callback?.onOwnershipChangeReceived(owns)
                    }

                    receiver()?.onControlCommandReceived(packet)
                }

                Opcodes.EAR_DETECTION -> receiver()?.onEarDetectionReceived(packet)

                Opcodes.CONVERSATION_AWARENESS -> receiver()?.onConversationAwarenessReceived(packet)

                Opcodes.HEADTRACKING -> {
                    val report = RtBuddyHeadTracking.parse(packet) ?: return
                    val discovered = report.discoveredService
                    if (discovered != null && discovered != headTrackingService && updateDeviceState(current) {
                            headTrackingService = discovered
                        }) {
                        receiver()?.onHeadTrackingServiceDiscovered()
                    }
                    val motion = report.motion ?: return
                    val service = headTrackingService
                    if ((service != null && motion.service == service ||
                            service == null && (motion.service == 14 || motion.service == 16)) && current()) {
                        callback?.onHeadTrackingReceived(motion)
                    }
                }

                Opcodes.PROXIMITY_KEYS_RSP -> receiver()?.onProximityKeysReceived(packet)

                Opcodes.STEM_PRESS -> receiver()?.onStemPressReceived(packet)

                Opcodes.AUDIO_SOURCE -> {
                    try {
                        val (mac, type) = parseAudioSourceResponse(packet)
                        if (!updateDeviceState(current) { audioSource = AudioSource(mac, type) }) return
                    } catch (e: Exception) {
                        Log.e(TAG, "Error parsing audio source response: ${e.message}")
                    }
                    receiver()?.onAudioSourceReceived(packet)
                }

                Opcodes.CONNECTED_DEVICES -> {
                    val parsed = parseConnectedDevicesResponse(packet)
                    if (!updateDeviceState(current) {
                        oldConnectedDevices = connectedDevices
                        connectedDevices = parsed
                    }) return
                    receiver()?.onConnectedDevicesReceived(parsed)
                }

                Opcodes.SMART_ROUTING_RESP -> {
                    val packetString = packet.decodeToString()
                    val sender =
                        packet.sliceArray(6..11).reversedArray().toHexString(addressHex)

                    // if (connectedDevices.find { it.mac == sender }?.type == null && packetString.contains("btName")) {
                    //     val nameStartIndex = packetString.indexOf("btName") + 8
                    //     val nameEndIndex = if (packetString.contains("other")) (packetString.indexOf("otherDevice") - 1) else (packetString.indexOf("nearbyAudio") - 1)
                    //     val name = packet.sliceArray(nameStartIndex..nameEndIndex).decodeToString()
                    //     connectedDevices.find { it.mac == sender }?.type = name
                    //     Log.d(TAG, "Device $sender is named $name")
                    // } // doesn't work, it's different for Mac and iPad. just hardcoding for now
                    val reportedType = listOf("iPad", "Mac", "iPhone", "Linux", "Android")
                        .firstOrNull { it in packetString }
                    if (!updateDeviceState(current) {
                        if (reportedType != null) connectedDevices.find { it.mac == sender }?.type = reportedType
                    }) return
                    if (BuildConfig.DEBUG) Log.d(
                        TAG,
                        "Smart Routing Response from $sender: $packetString, type: ${connectedDevices.find { it.mac == sender }?.type}"
                    )
                    if (current() && packetString.contains("SetOwnershipToFalse")) {
                        callback?.onOwnershipToFalseRequest(
                            sender,
                            packetString.contains("ReverseBannerTapped")
                        )
                    }
                    if (current() && packetString.contains("ShowNearbyUI")) {
                        callback?.onShowNearbyUI(sender)
                    }
                }

                Opcodes.HEADPHONE_ACCOMMODATION -> {
                    if (packet.size != 140) {
                        Log.w(
                            TAG,
                            "Received HEADPHONE_ACCOMMODATION packet of unexpected size: ${packet.size}, expected 140"
                        )
                        return
                    }
                    if (packet[6] != 0x84.toByte()) {
                        Log.w(
                            TAG,
                            "Received HEADPHONE_ACCOMMODATION packet with unexpected identifier: ${packet[6].toHexString()}, expected 0x84"
                        )
                        return
                    }

                    val receivedEq = parseAndStoreHeadphoneEq(packet, current) ?: return

                    if (BuildConfig.DEBUG) Log.d(
                        TAG,
                        "EQ Data set to: ${eqData.toList()}, eqOnPhone: $eqOnPhone, eqOnMedia: $eqOnMedia"
                    )

                    receiver()?.onHeadphoneAccommodationReceived(receivedEq)
                }

                Opcodes.INFORMATION -> {
                    if (BuildConfig.DEBUG) Log.d(TAG, "Parsing Information Packet")
                    val information = parseInformationPacket(packet)
                    receiver()?.onDeviceInformationReceived(information)
                }

                Opcodes.CUSTOM_EQ -> {
                    if (BuildConfig.DEBUG) Log.d(TAG, "Parsing CUSTOM_EQ: ${packet.toHexString()}")
                    val receivedEq = parseCustomEqPacket(packet)
                    if (!setCustomEqState(receivedEq, current)) return
                    receiver()?.onCustomEqReceived(receivedEq)
                }

                else -> {
                    if (BuildConfig.DEBUG) Log.d(TAG, "Unhandled opcode received: ${opcode.toHexString()}")
                    receiver()?.onUnknownPacketReceived(packet)
                }
            }
        } catch (e: IllegalArgumentException) {
            Log.w(TAG, "Invalid AACP packet for opcode ${packet[4]}", e)
        }
    }

    fun sendNotificationRequest(): Boolean {
        return sendDataPacket(createRequestNotificationPacket())
    }

    // A notification request is valid throughout the connection. All four flags are enabled.
    fun createRequestNotificationPacket(): ByteArray = byteArrayOf(Opcodes.REQUEST_NOTIFICATIONS, 0, -1, -1, -1, -1)

    fun sendSetFeatureFlagsPacket(): Boolean = sendDataPacket(createSetFeatureFlagsPacket())

    fun createSetFeatureFlagsPacket(): ByteArray = byteArrayOf(Opcodes.SET_FEATURE_FLAGS, 0, 0xD7.toByte()).copyOf(10)

    fun createHandshakePacket(): ByteArray = byteArrayOf(0, 0, 4, 0, 1, 0, 2).copyOf(16)

    fun sendStartHeadTracking(): Boolean = sendDataPacket(createStartHeadTrackingPacket())

    fun createStartHeadTrackingPacket(): ByteArray =
        RtBuddyHeadTracking.settingData(service = 14, enabled = true, request = byteArrayOf(8, 0xA1.toByte(), 2))

    fun createAlternateStartHeadTrackingPacket(): ByteArray =
        RtBuddyHeadTracking.settingData(service = 16, enabled = true, request = byteArrayOf(8, 0x73))

    fun sendStopHeadTracking(): Boolean = sendDataPacket(createStopHeadTrackingPacket())

    fun createStopHeadTrackingPacket(): ByteArray =
        RtBuddyHeadTracking.settingData(service = 78, enabled = false, request = byteArrayOf(8, 0x7E, 0x10, 2))

    fun createAlternateStopHeadTrackingPacket(): ByteArray =
        RtBuddyHeadTracking.settingData(service = 16, enabled = false, request = byteArrayOf(8, 0x75))

    fun sendRename(name: String): Boolean {
        return sendDataPacket(createRenamePacket(name))
    }

    fun createRenamePacket(name: String): ByteArray {
        require(me.kavishdevar.librepods.data.airPodsNameProblem(name) == null) { "Invalid AirPods name" }
        val nameBytes = name.toByteArray()
        return byteArrayOf(Opcodes.RENAME, 0, 1, nameBytes.size.toByte(), 0) + nameBytes
    }

    private val routingAddress = Regex("([0-9A-Fa-f]{2}:){5}[0-9A-Fa-f]{2}")

    private fun validRoutingAddresses(self: String, target: String? = null): Boolean {
        if (routingAddress.matches(self) && (target == null || routingAddress.matches(target))) return true
        val targetInfo = target?.let { ", targetMacAddress=$it" }.orEmpty()
        Log.w(TAG, "Invalid MAC address format, got: selfMacAddress=$self$targetInfo")
        return false
    }

    /** Legacy routing dictionaries have fixed lengths, padding and explicit string tags. */
    private inline fun routingPacket(
        target: String, size: Int, dictionaryTag: Int, fields: ByteBuffer.() -> Unit
    ): ByteArray {
        val buffer = ByteBuffer.allocate(size)
        buffer.put(target.split(":").map { it.toInt(16).toByte() }.toByteArray().reversedArray())
        buffer.put(byteArrayOf((size - 8).toByte(), 0, 1, dictionaryTag.toByte()))
        buffer.fields()
        return byteArrayOf(Opcodes.SMART_ROUTING, 0) + buffer.array()
    }

    private fun ByteBuffer.taggedText(tag: Int, value: String) {
        put(tag.toByte())
        put(value.toByteArray())
    }

    fun sendMediaInformationNewDevice(selfMacAddress: String, targetMacAddress: String): Boolean {
        if (!validRoutingAddresses(selfMacAddress, targetMacAddress)) return false
        Log.d(TAG, "SELFMAC: ${selfMacAddress}, TARGETMAC: $targetMacAddress")
        Log.d(TAG, "Sending Media Information packet to $targetMacAddress")
        return sendDataPacket(createMediaInformationNewDevicePacket(selfMacAddress, targetMacAddress))
    }

    fun createMediaInformationNewDevicePacket(
        selfMacAddress: String,
        targetMacAddress: String
    ): ByteArray = routingPacket(targetMacAddress, 116, 0xE5) {
        taggedText(0x4A, "playingApp")
        taggedText(0x42, "NA")
        taggedText(0x52, "hostStreamingState")
        taggedText(0x42, "NO")
        taggedText(0x49, "btAddress")
        taggedText(0x51, selfMacAddress)
        taggedText(0x46, "btName")
        taggedText(0x47, "Android")
        taggedText(0x58, "otherDeviceAudioCategory")
        put(byteArrayOf(0x30, 0x64))
    }

    fun sendHijackRequest(selfMacAddress: String): Boolean {
        if (!validRoutingAddresses(selfMacAddress)) return false
        var success = false
        for (connectedDevice in connectedDevices) {
            if (connectedDevice.mac != selfMacAddress) {
                Log.d(TAG, "Sending Hijack Request packet to ${connectedDevice.mac}")
                success = sendDataPacket(createHijackRequestPacket(connectedDevice.mac)) || success
            }
        }
        return success
    }

    fun createHijackRequestPacket(targetMacAddress: String): ByteArray = routingPacket(targetMacAddress, 106, 0xE5) {
        taggedText(0x4A, "localscore")
        put(byteArrayOf(0x30, 0x64))
        taggedText(0x46, "reason")
        taggedText(0x48, "Hijackv2")
        taggedText(0x51, "audioRoutingScore")
        put(byteArrayOf(0x31, 0x2D, 0x01))
        taggedText(0x5F, "audioRoutingSetOwnershipToFalse")
        put(0x01)
        taggedText(0x4B, "remotescore")
        put(0xA5.toByte())
    }

    fun sendMediaInformataion(selfMacAddress: String, streamingState: Boolean = false): Boolean {
        val packet = createMediaInformationData(selfMacAddress, streamingState) ?: return false
        return sendPacket(packet)
    }

    internal fun createMediaInformationData(selfMacAddress: String, streamingState: Boolean): ByteArray? {
        val self = me.kavishdevar.librepods.data.batteryHistoryIdentity(selfMacAddress) ?: return null
        val target = connectedDevices.asSequence()
            .mapNotNull { me.kavishdevar.librepods.data.batteryHistoryIdentity(it.mac) }
            .firstOrNull { it != self } ?: return null
        return createDataPacket(createMediaInformationPacket(self, target, streamingState))
    }

    /** Capture one host list and preserve the established routing packet order. */
    internal fun createTakeoverPackets(selfMacAddress: String, reverse: Boolean): List<ByteArray>? {
        val self = me.kavishdevar.librepods.data.batteryHistoryIdentity(selfMacAddress) ?: return null
        val targets = connectedDevices.mapNotNull { me.kavishdevar.librepods.data.batteryHistoryIdentity(it.mac) }
            .filter { it != self }.distinct()
        return buildList {
            add(createDataPacket(createControlCommandPacket(ControlCommandIdentifiers.OWNS_CONNECTION.value, byteArrayOf(1))))
            targets.firstOrNull()?.let { target ->
                add(createDataPacket(createMediaInformationPacket(self, target, false)))
                if (!reverse) add(createDataPacket(createSmartRoutingShowUIPacket(target)))
            }
            for (target in targets) add(createDataPacket(
                if (reverse) createHijackReversedPacket(target) else createHijackRequestPacket(target)
            ))
        }
    }

    internal fun sendTakeoverPackets(
        selfMacAddress: String, reverse: Boolean, socket: BluetoothSocket, canSend: () -> Boolean
    ): Boolean {
        val generation = deviceStateGeneration
        val current = { isCurrentDeviceSession(generation) && canSend() }
        val packets = createTakeoverPackets(selfMacAddress, reverse) ?: return false
        for (packet in packets) if (!sendPacket(packet, socket, current)) return false
        return current()
    }

    fun createMediaInformationPacket(
        selfMacAddress: String, targetMacAddress: String, streamingState: Boolean = true
    ): ByteArray = routingPacket(targetMacAddress, 138, 0xE5) {
        taggedText(0x4A, "PlayingApp")
        taggedText(0x56, "com.google.ios.youtube")
        taggedText(0x52, "HostStreamingState")
        taggedText(0x42, if (streamingState) "YES" else "NO")
        taggedText(0x49, "btAddress")
        taggedText(0x51, selfMacAddress)
        put("btName".toByteArray())
        taggedText(0x47, "Android")
        taggedText(0x58, "otherDeviceAudioCategory")
        put(byteArrayOf(0x31, 0x2D, 0x01))
    }

    fun sendSmartRoutingShowUI(selfMacAddress: String): Boolean {
        if (!validRoutingAddresses(selfMacAddress)) return false

        val targetMac = connectedDevices.find { it.mac != selfMacAddress }?.mac
        if (targetMac == null) {
            Log.w(TAG, "Cannot send Smart Routing Show UI packet: No connected device found")
            return false
        }
        Log.d(TAG, "Sending Smart Routing Show UI packet to $targetMac")
        return sendDataPacket(createSmartRoutingShowUIPacket(targetMac))
    }

    fun createSmartRoutingShowUIPacket(targetMacAddress: String): ByteArray = routingPacket(targetMacAddress, 134, 0xE6) {
        taggedText(0x5B, "SmartRoutingKeyShowNearbyUI")
        put(0x01)
        taggedText(0x4A, "localscore")
        put(0x31, 0x2D) // The existing wire format overwrites index 0x31 without advancing the cursor.
        put(0x01)
        taggedText(0x46, "reasonHhijackv2")
        taggedText(0x51, "audioRoutingScore")
        put(0xA2.toByte())
        taggedText(0x5F, "audioRoutingSetOwnershipToFalse")
        put(0x01)
        taggedText(0x4B, "remotescore")
        put(0xA2.toByte())
    }

    fun sendHijackReversed(selfMacAddress: String): Boolean {
        var success = false
        for (connectedDevice in connectedDevices) {
            if (connectedDevice.mac != selfMacAddress) {
                Log.d(TAG, "Sending Hijack Reversed packet to ${connectedDevice.mac}")
                success = sendDataPacket(createHijackReversedPacket(connectedDevice.mac)) || success
            }
        }
        return success
    }

    fun createHijackReversedPacket(targetMacAddress: String): ByteArray = routingPacket(targetMacAddress, 97, 0xE3) {
        taggedText(0x5F, "audioRoutingSetOwnershipToFalse")
        put(0x01)
        taggedText(0x59, "audioRoutingShowReverseUI")
        put(0x01)
        taggedText(0x46, "reason")
        taggedText(0x53, "ReverseBannerTapped")
    }


    fun sendAddTiPiDevice(selfMacAddress: String, targetMacAddress: String): Boolean {
        if (!validRoutingAddresses(selfMacAddress, targetMacAddress)) return false
        Log.d(TAG, "Sending Add TiPi Device packet to $targetMacAddress")
        return sendDataPacket(createAddTiPiDevicePacket(selfMacAddress, targetMacAddress))
    }

    fun createAddTiPiDevicePacket(selfMacAddress: String, targetMacAddress: String): ByteArray = routingPacket(targetMacAddress, 90, 0xE5) {
        taggedText(0x48, "idleTime")
        put(0x08)
        taggedText(0x47, "newTipi")
        put(0x01)
        taggedText(0x49, "btAddress")
        taggedText(0x51, selfMacAddress)
        taggedText(0x46, "btName")
        taggedText(0x47, "Android")
        taggedText(0x50, "nearbyAudioScore")
        put(0x0E)
    }

    data class ControlCommand(
        val identifier: Byte, val value: ByteArray
    ) {
        override fun equals(other: Any?): Boolean =
            other is ControlCommand && identifier == other.identifier && value.contentEquals(other.value)

        override fun hashCode() = 31 * identifier.toInt() + value.contentHashCode()

        companion object {
            fun fromByteArray(data: ByteArray): ControlCommand {
                var offset = 0
                while (data.size - offset >= 4 &&
                    data[offset] == 0x04.toByte() &&
                    data[offset + 1] == 0x00.toByte() &&
                    data[offset + 2] == 0x04.toByte() &&
                    data[offset + 3] == 0x00.toByte()
                ) {
                    offset += 4
                }
                if (data.size - offset < 7) {
                    throw IllegalArgumentException("Too short for ControlCommand")
                }
                if (data[offset] != Opcodes.CONTROL_COMMAND) {
                    throw IllegalArgumentException("Invalid opcode")
                }
                val start = offset + 3
                var end = start + 4
                // A zero command is represented by a single byte.
                while (end > start + 1 && data[end - 1] == 0.toByte()) end--
                return ControlCommand(data[offset + 2], data.copyOfRange(start, end))
            }
        }
    }

    internal fun createStemConfigValue(
        singlePressCustomized: Boolean, doublePressCustomized: Boolean,
        triplePressCustomized: Boolean, longPressCustomized: Boolean
    ): Byte = ((if (singlePressCustomized) 0x01 else 0) or
        (if (doublePressCustomized) 0x02 else 0) or
        (if (triplePressCustomized) 0x04 else 0) or
        (if (longPressCustomized) 0x08 else 0)).toByte()

    @OptIn(ExperimentalStdlibApi::class)
    fun sendStemConfigPacket(
        singlePressCustomized: Boolean = false,
        doublePressCustomized: Boolean = false,
        triplePressCustomized: Boolean = false,
        longPressCustomized: Boolean = false
    ): Boolean {
        val value = createStemConfigValue(singlePressCustomized, doublePressCustomized,
            triplePressCustomized, longPressCustomized)
        Log.d(TAG, "Sending Stem Config Packet with value: ${value.toHexString()}")
        return sendControlCommand(
            ControlCommandIdentifiers.STEM_CONFIG.value, value
        )
    }

    @OptIn(ExperimentalStdlibApi::class)
    fun sendPacket(packet: ByteArray): Boolean {
        val socket = BluetoothConnectionManager.aacpSocket ?: return false
        return sendPacket(packet, socket)
    }

    /** Queued settings retain the connection selected when the user edited them. */
    @OptIn(ExperimentalStdlibApi::class)
    fun sendPacket(packet: ByteArray, socket: BluetoothSocket, canSend: () -> Boolean = { true }): Boolean {
        val generation = deviceStateGeneration
        try {
            if (packet.size < 5) return false
            if (BuildConfig.DEBUG) Log.d(TAG, "Sending packet: ${packet.toHexString(packetHex)}")

            val controlCommand = if (packet[4] == Opcodes.CONTROL_COMMAND) {
                try {
                    ControlCommand.fromByteArray(packet).also {
                        if (ControlCommandIdentifiers.fromByte(it.identifier) == null) return false
                    }
                } catch (e: Exception) {
                    Log.w(TAG, "Invalid control command: ${e.message}")
                    callback?.onUnknownPacketReceived(packet)
                    return false
                }
            } else null
            val mode = controlCommand?.takeIf { it.identifier == ControlCommandIdentifiers.LISTENING_MODE.value }
                ?.value?.firstOrNull()?.toInt()
            val current = {
                isCurrentDeviceSession(generation) && socket === BluetoothConnectionManager.aacpSocket && socket.isConnected && canSend() &&
                    (mode == null || listeningModes?.let { mode in it() } != false)
            }
            if (!writeCurrentPacket(packet, current, { socket.outputStream })) return false
            // Failed or retired writes cannot populate the cache for the current link.
            if (controlCommand != null && current()) {
                setControlCommandStatusValue(ControlCommandIdentifiers.fromByte(controlCommand.identifier)!!, controlCommand.value, current)
            }
            return true
        } catch (e: Exception) {
            Log.e(TAG, "Error sending packet: ${e.message}")
            return false
        }
    }

    fun sendPhoneMediaEQ(eq: FloatArray, phone: Byte = 0x02.toByte(), media: Byte = 0x02.toByte()) {
        if (eq.size != 8) throw IllegalArgumentException("EQ must be 8 floats")
        val socket = BluetoothConnectionManager.aacpSocket ?: return
        val generation = deviceStateGeneration
        val ownedEq = eq.copyOf()
        val buffer = ByteBuffer.allocate(140).order(ByteOrder.LITTLE_ENDIAN)
        buffer.put(HEADER_BYTES)
        buffer.put(byteArrayOf(Opcodes.HEADPHONE_ACCOMMODATION, 0, 0x84.toByte(), 0, 2, 2, phone, media))
        val bands = buffer.asFloatBuffer()
        repeat(4) { bands.put(ownedEq) }
        if (sendPacket(buffer.array(), socket)) {
            setHeadphoneEqState(ownedEq, phone == 0x01.toByte(), media == 0x01.toByte()) {
                isCurrentDeviceSession(generation) && socket === BluetoothConnectionManager.aacpSocket && socket.isConnected
            }
        }
    }

    fun parseAudioSourceResponse(data: ByteArray): Pair<String, AudioSourceType> {

        if (data.size < 13) {
            throw IllegalArgumentException("Data array too short to parse Audio Source Response")
        }
        if (data[4] != Opcodes.AUDIO_SOURCE) {
            throw IllegalArgumentException("Data array does not start with AUDIO_SOURCE opcode")
        }
        val macBytes = data.sliceArray(6..11).reversedArray()
        val mac = macBytes.toHexString(addressHex)
        val typeByte = data[12]
        val type = AudioSourceType.fromByte(typeByte)
            ?: throw IllegalArgumentException("Unknown Audio Source Type: $typeByte")
        return Pair(mac, type)
    }

    fun parseConnectedDevicesResponse(data: ByteArray): List<ConnectedDevice> {
        if (BuildConfig.DEBUG) Log.d(
            TAG,
            "Parsing Connected Devices Response: ${data.toHexString(packetHex)}"
        )
        if (data.size < 9) {
            throw IllegalArgumentException("Data array too short to parse Connected Devices Response")
        }
        if (data[4] != Opcodes.CONNECTED_DEVICES) {
            throw IllegalArgumentException("Data array does not start with CONNECTED_DEVICES opcode")
        }
        val deviceCount = data[8].toInt() and 0xFF
        require(deviceCount <= (data.size - 9) / 8) { "Truncated connected devices list" }
        return List(deviceCount) { index ->
            val offset = 9 + 8 * index
            val mac = data.toHexString(offset, offset + 6, addressHex)
            ConnectedDevice(mac, data[offset + 6], data[offset + 7], connectedDevices.find { it.mac == mac }?.type)
        }
    }

    fun sendSomePacketIDontKnowWhatItIs() {
        // Enable equalizer settings on the device.
        sendDataPacket(byteArrayOf(0x29, 0, 0, -1, -1, -1, -1, -1, -1, -1))
    }

    fun disconnected() {
        Log.d(TAG, "Disconnected, clearing state")
        resetDeviceState()
    }

    @Synchronized
    internal fun resetDeviceState() {
        deviceStateGeneration++
        headTrackingService = null
        controlCommandStatusList.clear()
        // Subscriptions belong to their observers, which explicitly unregister.
        // The same service and ViewModel survive a Bluetooth reconnection.
        owns = false
        oldConnectedDevices = listOf()
        connectedDevices = listOf()
        audioSource = null
        storedEqData = FloatArray(8)
        eqOnPhone = false
        eqOnMedia = false
        customEq = CustomEq(state = 1, low = 50, mid = 50, high = 50)
    }

    fun parseInformationPacket(packet: ByteArray): AirPodsInformation {
        require(packet.size >= 7) { "Truncated information packet" }
        var index = 6
        while (index < packet.size && packet[index] != 0.toByte()) index++
        fun nextField(): String {
            while (index < packet.size && packet[index] == 0.toByte()) index++
            val start = index
            while (index < packet.size && packet[index] != 0.toByte()) index++
            return packet.decodeToString(start, index)
        }
        // The first non-empty field after the header precedes the device name.
        require(nextField().isNotEmpty()) { "Information packet has no fields" }

        return AirPodsInformation(
            name = nextField(),
            modelNumber = nextField(),
            manufacturer = nextField(),
            serialNumber = nextField(),
            version1 = nextField(),
            version2 = nextField(),
            hardwareRevision = nextField(),
            updaterIdentifier = nextField(),
            leftSerialNumber = nextField(),
            rightSerialNumber = nextField(),
            version3 = nextField(),
        )
    }

    fun sendCustomEqPacket(customEq: CustomEq): Boolean {
        return sendDataPacket(customEq.toPacket())
    }

    fun parseCustomEqPacket(packet: ByteArray): CustomEq {
        val (length, state, low, mid, high) = NativeEqualizer.decode(packet)
        if (length != 5) {
            Log.w(TAG, "parseCustomEqPacket: unexpected length ($length). parsing normally")
        }
        return CustomEq(state, low, mid, high)
    }
}
