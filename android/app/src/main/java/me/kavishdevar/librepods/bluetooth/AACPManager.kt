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
            const val ENABLE_HEADPHONE_EQ: Byte = 0x29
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
        val receivedEq = FloatArray(8)
        val flags = NativeEqualizer.decodeHeadphone(packet, receivedEq)
        return if (setHeadphoneEqState(receivedEq, flags and 1 != 0, flags and 2 != 0, canStore)) {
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
        fun onControlCommandReceived(controlCommand: ControlCommand)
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
        val event = NativeAacp.decodeStemPress(data)
        val press = event.toByte()
        val side = (event ushr 8).toByte()
        val type = StemPressType.fromByte(press)
            ?: throw IllegalArgumentException("Unknown Stem Press Type: $press")
        val bud = StemPressBudType.fromByte(side)
            ?: throw IllegalArgumentException("Unknown Stem Press Bud Type: $side")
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

    fun createControlCommandPacket(identifier: Byte, data: ByteArray): ByteArray =
        NativeAacp.encodeControlCommand(identifier, data, framed = false)

    internal fun createFramedControlCommandPacket(identifier: Byte, data: ByteArray): ByteArray =
        NativeAacp.encodeControlCommand(identifier, data, framed = true)

    fun sendDataPacket(data: ByteArray): Boolean = sendPacket(createDataPacket(data))

    fun sendControlCommand(identifier: Byte, value: ByteArray): Boolean =
        sendPacket(createFramedControlCommandPacket(identifier, value))

    fun sendControlCommand(identifier: Byte, value: Byte): Boolean = sendControlCommand(identifier, byteArrayOf(value))

    fun sendControlCommand(identifier: Byte, value: Boolean): Boolean =
        sendControlCommand(identifier, if (value) 1 else 2)

    fun sendControlCommand(identifier: Byte, value: Int): Boolean = sendControlCommand(identifier, value.toByte())

    fun parseProximityKeysResponse(data: ByteArray): Map<ProximityKeyType, ByteArray> {
        val keyOffsets = NativeAacp.proximityKeyOffsets(data)
        val keys = mutableMapOf<ProximityKeyType, ByteArray>()
        for (index in keyOffsets.indices step 2) {
            val type = ProximityKeyType.fromByte(keyOffsets[index].toByte())
            val offset = keyOffsets[index + 1]
            keys[type] = data.copyOfRange(offset, offset + 16)
        }
        return keys
    }

    fun sendRequestProximityKeys(type: Byte): Boolean {
        Log.d(TAG, "Requesting proximity keys of type: ${type.toString(16)}")
        return sendPacket(NativeAacp.encodeStartupRequest(Opcodes.PROXIMITY_KEYS_REQ, type, framed = true))
    }

    fun createRequestProximityKeysPacket(type: Byte): ByteArray =
        NativeAacp.encodeStartupRequest(Opcodes.PROXIMITY_KEYS_REQ, type, framed = false)

    /** Dispatches a socket read and returns an owned packet only when it needs a diagnostic log. */
    internal fun receiveSocketPacket(
        buffer: ByteArray, size: Int, generation: Long, canReceive: () -> Boolean
    ): ByteArray? {
        if (size < 6 || buffer[4] != Opcodes.HEADTRACKING || !RtBuddyHeadTracking.complete(buffer, size)) {
            return buffer.copyOf(size).also { receivePacket(it, generation, canReceive) }
        }
        val current = { isCurrentDeviceSession(generation) && canReceive() }
        if (!current() || receiveHeadTracking(buffer, size, current)) return null
        return buffer.copyOf(size)
    }

    @OptIn(ExperimentalStdlibApi::class)
    @JvmOverloads
    fun receivePacket(packet: ByteArray, generation: Long = deviceStateGeneration, canReceive: () -> Boolean = { true }) {
        val current = { isCurrentDeviceSession(generation) && canReceive() }
        fun receiver() = if (current()) callback else null
        if (!current()) return
        val opcode = NativeAacp.receivedOpcode(packet)
        if (opcode < 0) {
            val message = when (opcode) {
                NativeAacp.INVALID_HEADER ->
                    "Received packet does not start with expected header: ${aacpDiagnosticPayload(packet, packetHex)}"
                NativeAacp.SHORT_HEADER ->
                    "Received packet too short: ${aacpDiagnosticPayload(packet, packetHex)}"
                NativeAacp.TRUNCATED_PAYLOAD -> "Truncated opcode ${packet[4]}: ${packet.size} bytes"
                else -> "Invalid AACP frame"
            }
            Log.w(TAG, message)
            return
        }

        try {
            when (val wireOpcode = opcode.toByte()) {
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

                    receiver()?.onControlCommandReceived(controlCommand)
                }

                Opcodes.EAR_DETECTION -> receiver()?.onEarDetectionReceived(packet)

                Opcodes.CONVERSATION_AWARENESS -> receiver()?.onConversationAwarenessReceived(packet)

                Opcodes.HEADTRACKING -> {
                    receiveHeadTracking(packet, packet.size, current)
                }

                Opcodes.PROXIMITY_KEYS_RSP -> receiver()?.onProximityKeysReceived(packet)

                Opcodes.STEM_PRESS -> {
                    if (BuildConfig.DEBUG) Log.d(TAG, "Parsing Stem Press Response: ${packet.toHexString(packetHex)}")
                    receiver()?.onStemPressReceived(packet)
                }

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
                    if (BuildConfig.DEBUG) Log.d(TAG, "Parsing Connected Devices Response: ${packet.toHexString(packetHex)}")
                    val parsed = parseConnectedDevicesResponse(packet)
                    if (!updateDeviceState(current) {
                        oldConnectedDevices = connectedDevices
                        connectedDevices = parsed
                    }) return
                    receiver()?.onConnectedDevicesReceived(parsed)
                }

                Opcodes.SMART_ROUTING_RESP -> {
                    val reply = NativeAacp.decodeRoutingReply(packet)
                    val flags = NativeAacp.senderMetadata(reply).toInt()
                    val sender = NativeAacp.senderAddress(reply)
                    val reportedType = NativeAacp.routingDeviceType(flags)
                    if (!updateDeviceState(current) {
                        if (reportedType != null) connectedDevices.find { it.mac == sender }?.type = reportedType
                    }) return
                    if (BuildConfig.DEBUG) Log.d(
                        TAG,
                        "Smart Routing Response from $sender: ${packet.decodeToString()}, type: ${connectedDevices.find { it.mac == sender }?.type}"
                    )
                    if (current() && flags and NativeAacp.SET_OWNERSHIP_TO_FALSE != 0) {
                        callback?.onOwnershipToFalseRequest(
                            sender,
                            flags and NativeAacp.REVERSE_BANNER_TAPPED != 0
                        )
                    }
                    if (current() && flags and NativeAacp.SHOW_NEARBY_UI != 0) {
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
                    if (BuildConfig.DEBUG) Log.d(TAG, "Unhandled opcode received: ${wireOpcode.toHexString()}")
                    receiver()?.onUnknownPacketReceived(packet)
                }
            }
        } catch (e: IllegalArgumentException) {
            Log.w(TAG, "Invalid AACP packet for opcode ${packet[4]}", e)
        }
    }

    /** Returns true when this frame contains a motion sample, even if its service is filtered. */
    private fun receiveHeadTracking(packet: ByteArray, size: Int, current: () -> Boolean): Boolean {
        val report = RtBuddyHeadTracking.parseComplete(packet, size) ?: return false
        val discovered = report.discoveredService
        if (discovered != null && discovered != headTrackingService && updateDeviceState(current) {
                headTrackingService = discovered
            } && current()) {
            callback?.onHeadTrackingServiceDiscovered()
        }
        val motion = report.motion ?: return false
        val service = headTrackingService
        if ((service != null && motion.service == service ||
                service == null && (motion.service == 14 || motion.service == 16)) && current()) {
            callback?.onHeadTrackingReceived(motion)
        }
        return true
    }

    fun sendNotificationRequest(): Boolean =
        sendPacket(NativeAacp.encodeStartupRequest(Opcodes.REQUEST_NOTIFICATIONS, 0, framed = true))

    // A notification request is valid throughout the connection. All four flags are enabled.
    fun createRequestNotificationPacket(): ByteArray =
        NativeAacp.encodeStartupRequest(Opcodes.REQUEST_NOTIFICATIONS, 0, framed = false)

    fun sendSetFeatureFlagsPacket(): Boolean =
        sendPacket(NativeAacp.encodeStartupRequest(Opcodes.SET_FEATURE_FLAGS, 0, framed = true))

    fun createSetFeatureFlagsPacket(): ByteArray =
        NativeAacp.encodeStartupRequest(Opcodes.SET_FEATURE_FLAGS, 0, framed = false)

    fun createHandshakePacket(): ByteArray = NativeAacp.handshakePacket()

    fun sendStartHeadTracking(): Boolean =
        sendPacket(createFramedHeadTrackingPacket(enabled = true, alternate = false))

    fun createStartHeadTrackingPacket(): ByteArray =
        RtBuddyHeadTracking.legacySettingPacket(enabled = true, alternate = false, framed = false)

    fun createAlternateStartHeadTrackingPacket(): ByteArray =
        RtBuddyHeadTracking.legacySettingPacket(enabled = true, alternate = true, framed = false)

    fun sendStopHeadTracking(): Boolean =
        sendPacket(createFramedHeadTrackingPacket(enabled = false, alternate = false))

    fun createStopHeadTrackingPacket(): ByteArray =
        RtBuddyHeadTracking.legacySettingPacket(enabled = false, alternate = false, framed = false)

    fun createAlternateStopHeadTrackingPacket(): ByteArray =
        RtBuddyHeadTracking.legacySettingPacket(enabled = false, alternate = true, framed = false)

    internal fun createFramedHeadTrackingPacket(enabled: Boolean, alternate: Boolean): ByteArray =
        RtBuddyHeadTracking.legacySettingPacket(enabled, alternate, framed = true)

    fun sendRename(name: String): Boolean {
        return sendPacket(createFramedRenamePacket(name))
    }

    fun createRenamePacket(name: String): ByteArray = createRenamePacket(name, framed = false)

    internal fun createFramedRenamePacket(name: String): ByteArray = createRenamePacket(name, framed = true)

    private fun createRenamePacket(name: String, framed: Boolean): ByteArray {
        require(me.kavishdevar.librepods.data.airPodsNameProblem(name) == null) { "Invalid AirPods name" }
        return NativeAacp.encodeRename(name, framed)
    }

    private val routingAddress = Regex("([0-9A-Fa-f]{2}:){5}[0-9A-Fa-f]{2}")

    private fun validRoutingAddresses(self: String, target: String? = null): Boolean {
        if (routingAddress.matches(self) && (target == null || routingAddress.matches(target))) return true
        val targetInfo = target?.let { ", targetMacAddress=$it" }.orEmpty()
        Log.w(TAG, "Invalid MAC address format, got: selfMacAddress=$self$targetInfo")
        return false
    }

    private enum class RoutingRequest(val code: Int) {
        NEW_DEVICE_MEDIA(0), MEDIA_STOPPED(1), MEDIA_PLAYING(2), TAKEOVER(3),
        SHOW_NEARBY_UI(4), REVERSE_TAKEOVER(5), ADD_DEVICE(6)
    }

    private fun routingPacket(request: RoutingRequest, target: String, source: String? = null, framed: Boolean): ByteArray =
        NativeAacp.encodeRoutingRequest(request.code, target, source, framed)

    private fun mediaRoutingRequest(streamingState: Boolean): RoutingRequest =
        if (streamingState) RoutingRequest.MEDIA_PLAYING else RoutingRequest.MEDIA_STOPPED

    fun sendMediaInformationNewDevice(selfMacAddress: String, targetMacAddress: String): Boolean {
        if (!validRoutingAddresses(selfMacAddress, targetMacAddress)) return false
        Log.d(TAG, "SELFMAC: ${selfMacAddress}, TARGETMAC: $targetMacAddress")
        Log.d(TAG, "Sending Media Information packet to $targetMacAddress")
        return sendPacket(routingPacket(RoutingRequest.NEW_DEVICE_MEDIA, targetMacAddress, selfMacAddress, framed = true))
    }

    fun createMediaInformationNewDevicePacket(
        selfMacAddress: String,
        targetMacAddress: String
    ): ByteArray = routingPacket(RoutingRequest.NEW_DEVICE_MEDIA, targetMacAddress, selfMacAddress, framed = false)

    fun sendHijackRequest(selfMacAddress: String): Boolean {
        if (!validRoutingAddresses(selfMacAddress)) return false
        var success = false
        for (connectedDevice in connectedDevices) {
            if (connectedDevice.mac != selfMacAddress) {
                Log.d(TAG, "Sending Hijack Request packet to ${connectedDevice.mac}")
                success = sendPacket(routingPacket(RoutingRequest.TAKEOVER, connectedDevice.mac, framed = true)) || success
            }
        }
        return success
    }

    fun createHijackRequestPacket(targetMacAddress: String): ByteArray =
        routingPacket(RoutingRequest.TAKEOVER, targetMacAddress, framed = false)

    fun sendMediaInformataion(selfMacAddress: String, streamingState: Boolean = false): Boolean {
        val packet = createMediaInformationData(selfMacAddress, streamingState) ?: return false
        return sendPacket(packet)
    }

    internal fun createMediaInformationData(selfMacAddress: String, streamingState: Boolean): ByteArray? {
        val self = me.kavishdevar.librepods.data.batteryHistoryIdentity(selfMacAddress) ?: return null
        val target = connectedDevices.asSequence()
            .mapNotNull { me.kavishdevar.librepods.data.batteryHistoryIdentity(it.mac) }
            .firstOrNull { it != self } ?: return null
        return routingPacket(mediaRoutingRequest(streamingState), target, self, framed = true)
    }

    /** Capture one host list and preserve the established routing packet order. */
    internal fun createTakeoverPackets(selfMacAddress: String, reverse: Boolean): List<ByteArray>? {
        val self = me.kavishdevar.librepods.data.batteryHistoryIdentity(selfMacAddress) ?: return null
        val targets = connectedDevices.mapNotNull { me.kavishdevar.librepods.data.batteryHistoryIdentity(it.mac) }
            .filter { it != self }.distinct()
        return buildList {
            add(createFramedControlCommandPacket(ControlCommandIdentifiers.OWNS_CONNECTION.value, byteArrayOf(1)))
            targets.firstOrNull()?.let { target ->
                add(routingPacket(RoutingRequest.MEDIA_STOPPED, target, self, framed = true))
                if (!reverse) add(routingPacket(RoutingRequest.SHOW_NEARBY_UI, target, framed = true))
            }
            val request = if (reverse) RoutingRequest.REVERSE_TAKEOVER else RoutingRequest.TAKEOVER
            for (target in targets) add(routingPacket(request, target, framed = true))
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
    ): ByteArray = routingPacket(mediaRoutingRequest(streamingState), targetMacAddress, selfMacAddress, framed = false)

    fun sendSmartRoutingShowUI(selfMacAddress: String): Boolean {
        if (!validRoutingAddresses(selfMacAddress)) return false

        val targetMac = connectedDevices.find { it.mac != selfMacAddress }?.mac
        if (targetMac == null) {
            Log.w(TAG, "Cannot send Smart Routing Show UI packet: No connected device found")
            return false
        }
        Log.d(TAG, "Sending Smart Routing Show UI packet to $targetMac")
        return sendPacket(routingPacket(RoutingRequest.SHOW_NEARBY_UI, targetMac, framed = true))
    }

    fun createSmartRoutingShowUIPacket(targetMacAddress: String): ByteArray =
        routingPacket(RoutingRequest.SHOW_NEARBY_UI, targetMacAddress, framed = false)

    fun sendHijackReversed(selfMacAddress: String): Boolean {
        var success = false
        for (connectedDevice in connectedDevices) {
            if (connectedDevice.mac != selfMacAddress) {
                Log.d(TAG, "Sending Hijack Reversed packet to ${connectedDevice.mac}")
                success = sendPacket(routingPacket(RoutingRequest.REVERSE_TAKEOVER, connectedDevice.mac, framed = true)) || success
            }
        }
        return success
    }

    fun createHijackReversedPacket(targetMacAddress: String): ByteArray =
        routingPacket(RoutingRequest.REVERSE_TAKEOVER, targetMacAddress, framed = false)


    fun sendAddTiPiDevice(selfMacAddress: String, targetMacAddress: String): Boolean {
        if (!validRoutingAddresses(selfMacAddress, targetMacAddress)) return false
        Log.d(TAG, "Sending Add TiPi Device packet to $targetMacAddress")
        return sendPacket(routingPacket(RoutingRequest.ADD_DEVICE, targetMacAddress, selfMacAddress, framed = true))
    }

    fun createAddTiPiDevicePacket(selfMacAddress: String, targetMacAddress: String): ByteArray =
        routingPacket(RoutingRequest.ADD_DEVICE, targetMacAddress, selfMacAddress, framed = false)

    data class ControlCommand(
        val identifier: Byte, val value: ByteArray
    ) {
        override fun equals(other: Any?): Boolean =
            other is ControlCommand && identifier == other.identifier && value.contentEquals(other.value)

        override fun hashCode() = 31 * identifier.toInt() + value.contentHashCode()

        companion object {
            fun fromByteArray(data: ByteArray): ControlCommand {
                val decoded = NativeAacp.decodeControlCommand(data)
                val value = ByteArray((decoded ushr 40).toInt()) { (decoded ushr (8 * (it + 1))).toByte() }
                return ControlCommand(decoded.toByte(), value)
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
        if (sendPacket(NativeEqualizer.encodeHeadphone(ownedEq, phone, media), socket)) {
            setHeadphoneEqState(ownedEq, phone == 0x01.toByte(), media == 0x01.toByte()) {
                isCurrentDeviceSession(generation) && socket === BluetoothConnectionManager.aacpSocket && socket.isConnected
            }
        }
    }

    fun parseAudioSourceResponse(data: ByteArray): Pair<String, AudioSourceType> {
        val source = NativeAacp.decodeAudioSource(data)
        val typeByte = NativeAacp.senderMetadata(source)
        val type = AudioSourceType.fromByte(typeByte)
            ?: throw IllegalArgumentException("Unknown Audio Source Type: $typeByte")
        return Pair(NativeAacp.senderAddress(source), type)
    }

    fun parseConnectedDevicesResponse(data: ByteArray): List<ConnectedDevice> {
        val deviceCount = NativeAacp.connectedDeviceCount(data)
        val previous = connectedDevices
        return List(deviceCount) { index ->
            val offset = 9 + 8 * index
            val mac = data.toHexString(offset, offset + 6, addressHex)
            ConnectedDevice(mac, data[offset + 6], data[offset + 7], previous.find { it.mac == mac }?.type)
        }
    }

    fun sendSomePacketIDontKnowWhatItIs() {
        // Enable equalizer settings on the device.
        sendPacket(NativeAacp.encodeStartupRequest(Opcodes.ENABLE_HEADPHONE_EQ, 0, framed = true))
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
        val ranges = NativeAacp.informationRanges(packet)
        var index = 0
        fun nextField(): String {
            val start = ranges[index]
            val end = ranges[index + 1]
            index += 2
            return packet.decodeToString(start, end)
        }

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
        return sendPacket(customEq.toFramedPacket())
    }

    fun parseCustomEqPacket(packet: ByteArray): CustomEq {
        val fields = NativeEqualizer.decode(packet)
        val length = fields.toInt() and 0xffff
        if (length != 5) {
            Log.w(TAG, "parseCustomEqPacket: unexpected length ($length). parsing normally")
        }
        return CustomEq(
            state = (fields ushr 16).toByte().toInt(),
            low = (fields ushr 24).toByte().toInt(),
            mid = (fields ushr 32).toByte().toInt(),
            high = (fields ushr 40).toByte().toInt(),
        )
    }
}
