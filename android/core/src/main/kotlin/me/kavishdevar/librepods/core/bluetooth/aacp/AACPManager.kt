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

package me.kavishdevar.librepods.core.bluetooth.aacp

import me.kavishdevar.librepods.core.bluetooth.aacp.packet.renameProblem
import me.kavishdevar.librepods.data.toggledListeningMask
import me.kavishdevar.librepods.core.data.heartrate.withHeartRateReport
import me.kavishdevar.librepods.core.data.heartrate.supportsHeartRate
import me.kavishdevar.librepods.core.data.heartrate.expireHeartRate
import me.kavishdevar.librepods.core.data.recording.Recording
import me.kavishdevar.librepods.core.data.recording.RecordingError
import me.kavishdevar.librepods.core.data.recording.RecordingInput
import me.kavishdevar.librepods.core.data.recording.RecordingStream
import me.kavishdevar.librepods.core.data.audio.MicrophoneState
import me.kavishdevar.librepods.core.devices.ConnectionState
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import me.kavishdevar.librepods.bluetooth.RtBuddyHeadTracking
import me.kavishdevar.librepods.data.listeningTarget
import android.bluetooth.BluetoothSocket
import android.os.ParcelUuid
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.map
import me.kavishdevar.librepods.core.bluetooth.aacp.packet.AACPPacket
import me.kavishdevar.librepods.core.bluetooth.aacp.packet.AACPPacketType
import me.kavishdevar.librepods.core.bluetooth.aacp.packet.AudioSourcePacket
import me.kavishdevar.librepods.core.bluetooth.aacp.packet.BatteryInfoPacket
import me.kavishdevar.librepods.core.bluetooth.aacp.packet.BudRolePacket
import me.kavishdevar.librepods.core.bluetooth.aacp.packet.ConnectedDevicesPacket
import me.kavishdevar.librepods.core.bluetooth.aacp.packet.ControlCommandPacket
import me.kavishdevar.librepods.core.bluetooth.aacp.packet.CustomEqPacket
import me.kavishdevar.librepods.core.bluetooth.aacp.packet.EarDetectionResponsePacket
import me.kavishdevar.librepods.core.bluetooth.aacp.packet.InformationPacket
import me.kavishdevar.librepods.core.bluetooth.aacp.packet.MagicKeyResponsePacket
import me.kavishdevar.librepods.core.bluetooth.aacp.packet.RTBuddyPacket
import me.kavishdevar.librepods.core.bluetooth.aacp.packet.RenamePacket
import me.kavishdevar.librepods.core.bluetooth.aacp.packet.StemPressPacket
import me.kavishdevar.librepods.core.bluetooth.aacp.rtbuddy.proto.SensorDataWX
import me.kavishdevar.librepods.core.bluetooth.aacp.rtbuddy.proto.SensorServiceType
import me.kavishdevar.librepods.core.bluetooth.aacp.types.AppleEvent
import me.kavishdevar.librepods.core.bluetooth.aacp.types.Capability
import me.kavishdevar.librepods.core.bluetooth.aacp.types.CapabilityEntry
import me.kavishdevar.librepods.core.bluetooth.aacp.types.ConnectOpcode
import me.kavishdevar.librepods.core.bluetooth.aacp.types.ControlCommand
import me.kavishdevar.librepods.core.bluetooth.aacp.types.ControlCommandIdentifier
import me.kavishdevar.librepods.core.bluetooth.aacp.types.CustomEq
import me.kavishdevar.librepods.core.bluetooth.aacp.types.MagicKeyType
import me.kavishdevar.librepods.core.bluetooth.aacp.types.MessageOpcode
import me.kavishdevar.librepods.core.bluetooth.aacp.types.RTBuddyDescriptor
import me.kavishdevar.librepods.core.bluetooth.aacp.types.SensorDataWxBuddyPayload
import me.kavishdevar.librepods.core.data.apple.BuddyState
import me.kavishdevar.librepods.core.data.audio.MicrophoneFrame
import me.kavishdevar.librepods.core.data.heartrate.HeartRateSample
import me.kavishdevar.librepods.core.devices.AppleDevice
import me.kavishdevar.librepods.core.devices.BatterySource
import me.kavishdevar.librepods.core.devices.BatteryStatus
import me.kavishdevar.librepods.core.devices.DeviceComponent
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.time.Clock
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

class AACPManager(private val device: AppleDevice) {
    private val TAG = "AACPManager"
    private val diagnostics = ControlDiagnostics()
    val packetTrace = diagnostics.packets
    val firstResponse = diagnostics.firstResponse

    fun setPacketTracing(enabled: Boolean) = diagnostics.configure(enabled)

    private fun acknowledge(packet: AACPPacket) {
        if (diagnostics.record(packet)) ticket?.let { health.controlPacket(it) }
    }

    @Volatile var sessionId = nextControlSession()
        private set
    val peer get() = device.macAddress.value
    private val health = me.kavishdevar.librepods.services.ConnectionHealthMonitor(
        android.os.SystemClock::elapsedRealtime
    ).apply {
        selectPeer(device.macAddress.value)
        started()
    }
    private var ticket: me.kavishdevar.librepods.services.ConnectionHealthMonitor.ControlTicket? = null
    fun healthSnapshot() = health.snapshot()
    fun profileChanged(profile: me.kavishdevar.librepods.data.HealthAudioProfile, state: Int) {
        val selection = health.selection() ?: return
        val observed = when (state) {
            android.bluetooth.BluetoothProfile.STATE_CONNECTED -> me.kavishdevar.librepods.data.HealthProfileState.CONNECTED
            android.bluetooth.BluetoothProfile.STATE_DISCONNECTED -> me.kavishdevar.librepods.data.HealthProfileState.DISCONNECTED
            android.bluetooth.BluetoothProfile.STATE_CONNECTING -> me.kavishdevar.librepods.data.HealthProfileState.CONNECTING
            android.bluetooth.BluetoothProfile.STATE_DISCONNECTING -> me.kavishdevar.librepods.data.HealthProfileState.DISCONNECTING
            else -> return
        }
        health.profileChanged(selection, profile, observed)
    }

    @Volatile private var stopped = false

    fun stopMonitoring() {
        stopped = true
        device.audioProfiles.close()
        health.close()
        disconnect()
        session.closeHistory()
    }

    private val session = me.kavishdevar.librepods.data.DeviceSession(device)
    fun widgetReadings() = session.widgetReadings()
    val historyChanges = session.historyUpdates.map { Unit }
    fun historicalReadings(days: Int) = session.historicalReadings(days)
    val batterySessions = session.snapshots
    val sceneResults = session.results
    private val lifecycleLock = Any()
    private val writeLock = Any()
    @Volatile private var uiWrites: SessionWrites? = null

    fun applyScene(id: me.kavishdevar.librepods.data.ScenePresetId, premium: () -> Boolean) {
        synchronized(lifecycleLock) {
            val owner = socket ?: return
            session.apply(id, premium) { identifier, value ->
                synchronized(writeLock) {
                    if (owner !== socket) false
                    else writeControl(identifier, byteArrayOf(value.toByte()), owner)
                }
            }
        }
    }

    @Volatile private var socket: BluetoothSocket? = null

    @Volatile private var rtBuddyManager: RTBuddyManager? = null
    private var connectionScope: CoroutineScope? = null
    private var motion: MotionStream? = null

    private fun updatePreviewState(stream: MotionStream) {
        val phase = stream.previewState
        if (device.state.value.headTrackingState != phase) {
            device.updateState { it.copy(headTrackingState = phase) }
        }
    }

    internal fun updatePreviewInterval(interval: Duration) = synchronized(lifecycleLock) {
        motion?.let { stream ->
            stream.updatePreviewInterval(interval)
            updatePreviewState(stream)
        }
    }

    /** Start a detector before releasing the socket lock, so retirement also stops the detector. */
    internal fun startGesture(who: MotionConsumer, expected: Long, start: () -> Boolean): Boolean =
        synchronized(lifecycleLock) {
            if (expected != sessionId || device.connectionState.value != ConnectionState.CONNECTED) return false
            when (who) {
                MotionConsumer.PREVIEW -> if (motion?.previewState != BuddyState.ACTIVE) return false
                MotionConsumer.CALL -> if (!motionRequested(who, true)) return false
            }
            start()
        }

    internal fun motionRequested(who: MotionConsumer, enabled: Boolean): Boolean = synchronized(lifecycleLock) {
        val stream = motion ?: return false
        stream.subscribe(who, enabled, device.metadata.value, device.settings.value.headTrackingInterval)
        updatePreviewState(stream)
        if (!stream.active) device.headTracking.reset()
        else if (stream.previewState == BuddyState.INACTIVE) device.headTracking.posture.reset()
        true
    }

    private suspend fun sendDelayedInitPackets(owner: BluetoothSocket) {
        val steps = listOf<() -> Unit>(
            { connectService4(owner) }, { sendSourceFeatureCapabilities(owner) },
            { sendNotificationRequest(owner) }, { sendCountryCode(owner) },
            { sendRequestMagicKeys(owner, (MagicKeyType.IRK.value + MagicKeyType.ENC_KEY.value).toByte()) }
        )
        for ((index, step) in steps.withIndex()) {
            if (index > 0) delay(200.milliseconds)
            synchronized(writeLock) {
                if (socket !== owner || !owner.isConnected) return
                step()
            }
        }
    }

    internal suspend fun connect(expected: Long): Boolean {
        if (stopped || sessionId != expected) return false
        val owner = try {
            device.createSocket(ParcelUuid.fromString("74ec2172-0bad-4d01-8f77-997b2be0722a"), 4097)
        } catch (e: Exception) {
            Log.e(TAG, "failed to create socket", e)
            return false
        }
        synchronized(lifecycleLock) {
            if (stopped || sessionId != expected || socket != null ||
                device.connectionState.value != ConnectionState.CONNECTING) {
                runCatching { owner.close() }
                return false
            }
            socket = owner
        }
        if (!connectWithin(abort = { retire(owner) }) {
                owner.connect()
                owner.isConnected
            }) return false

        val scope = synchronized(lifecycleLock) {
            if (socket !== owner) return false
            if (stopped || sessionId != expected || device.connectionState.value != ConnectionState.CONNECTING) {
                retire(owner)
                return false
            }
            sessionId = nextControlSession()
            session.open()
            ticket = health.selection()?.let(health::controlOpened)
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
            connectionScope = scope
            uiWrites = SessionWrites(scope, sessionId)
            val sensors = RTBuddyManager { sendPacket(it, owner) }
            rtBuddyManager = sensors
            val stream = MotionStream()
            motion = stream
            stream.start(scope, sensors::setMotionInterval) { request ->
                synchronized(lifecycleLock) {
                    if (socket === owner && stream.releaseIfStalled(request)) {
                        device.resetMotion()
                        device.updateState { it.copy(headTrackingState = BuddyState.INACTIVE) }
                    }
                }
            }
            device.connected()
            scope
        }
        scope.launch {
            sendDelayedInitPackets(owner)
            delay(3.seconds)
            sendDelayedInitPackets(owner)
        }
        scope.launch {
            val buffer = ByteArray(1024)
            try {
                while (owner.isConnected && socket === owner) {
                    val count = owner.inputStream.read(buffer)
                    if (count < 0) break
                    if (count == 0) continue
                    synchronized(lifecycleLock) {
                        if (socket !== owner) return@launch
                        try {
                            processPacket(buffer.copyOf(count))
                        } catch (e: Exception) {
                            Log.w(TAG, "Invalid incoming packet (${e.javaClass.simpleName})")
                        }
                    }
                }
            } catch (e: Exception) {
                if (socket === owner) Log.w(TAG, "Control channel closed", e)
            } finally {
                retire(owner)
            }
        }
        return true
    }

    private fun retire(owner: BluetoothSocket) {
        synchronized(lifecycleLock) {
            if (socket !== owner) return
            disconnect()
        }
    }

    fun sendRawPacket(data: ByteArray, session: Long): Boolean {
        val owner = socket ?: return false
        if (data.size !in 6..1024 || session != sessionId) return false
        val packet = AACPPacket.createUnknownPacket(
            opcode = MessageOpcode.fromByte(data[4]),
            payload = data.copyOfRange(6, data.size),
            type = AACPPacketType.fromByte(data[0]),
            service = data[2]
        )
        return sendPacket(packet, owner)
    }

    fun sendPacket(packet: AACPPacket): Boolean = sendPacket(packet, socket)

    private fun sendPacket(packet: AACPPacket, expected: BluetoothSocket?): Boolean {
        try {
            val socket = expected ?: run {
                Log.e(TAG, "Can't send packet: Socket is null")
                return false
            }

            if (socket.isConnected) {
                synchronized(socket) {
                    if (this.socket !== socket) return false
                    socket.outputStream.write(packet.rawPacket)
                    socket.outputStream.flush()
                }
                synchronized(lifecycleLock) {
                    if (this.socket !== socket) return false
                    diagnostics.record(packet)
                }

                return true
            } else {
                Log.d(TAG, "Can't send packet: Socket not initialized or connected")
                return false
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error sending packet: ${e.message}")
            return false
        }
    }

    private fun processPacket(packet: ByteArray) {
        if (!isControlMessage(packet)) return
        val opcode = packet[4]
        val message = MessageOpcode.fromByte(opcode)
        when (message) {
            MessageOpcode.BATTERY_INFO, MessageOpcode.CONTROL_COMMAND,
            MessageOpcode.EAR_DETECTION, MessageOpcode.INFORMATION -> Unit // Recorded after parsing.
            else -> diagnostics.noteIncoming(opcode, packet.size - 6)
        }
        when (message) {
            MessageOpcode.BUD_ROLE -> {
                val packet = BudRolePacket.parse(packet)

                device.updateState { it.copy(primaryComponent = packet.primary) }
            }
            MessageOpcode.CAPABILITIES -> {
                val capabilities = parseCapabilitiesResponse(packet)
                device.updateState { it.copy(capabilities = capabilities) }
            }

            MessageOpcode.BATTERY_INFO -> {
                val batteryPacket = BatteryInfoPacket.parse(packet).also(::acknowledge)
                session.record(batteryPacket.batteries,
                    complete = packet.size == 22 && packet[5].toInt() == 0 && packet[6].toInt() == 3)
                val cacheDisconnectedComponentBattery =
                    device.settings.value.cacheDisconnectedComponentBattery

                device.updateState { state ->
                    val previous = state.battery.associateBy { it.component }

                    val updates = batteryPacket.batteries.associate { battery ->
                        val existing = previous[battery.component]

                        battery.component to if (
                            cacheDisconnectedComponentBattery &&
                            battery.status == BatteryStatus.DISCONNECTED &&
                            existing != null &&
                            battery.source == BatterySource.AACP
                        ) {
                            battery.copy(level = existing.level)
                        } else {
                            battery
                        }
                    }

                    val merged = if (cacheDisconnectedComponentBattery) {
                        (state.battery.filterNot { it.component in updates } + updates.values).toSet()
                    } else {
                        updates.values.toSet()
                    }

                    state.copy(
                        battery = merged,
                    )
                }
            }

            MessageOpcode.CONTROL_COMMAND -> {
                val controlCommandPacket = ControlCommandPacket.parse(packet).also(::acknowledge)
                val controlCommand = controlCommandPacket.controlCommand
                controlCommand.value.firstOrNull()?.let { session.report(controlCommand.identifier, it) }

                device.updateState {
                    it.copy(
                        controlStates = it.controlStates + (controlCommand.identifier to controlCommand.value),
                        owns = if (controlCommand.identifier == ControlCommandIdentifier.OWNS_CONNECTION) {
                            controlCommand.value[0] == 1.toByte()
                        } else it.owns
                    )
                }
            }

            MessageOpcode.EAR_DETECTION -> {
                val earDetectionResponsePacket = EarDetectionResponsePacket.parse(packet, device.state.value.primaryComponent == DeviceComponent.LEFT).also(::acknowledge)

                device.updateState { it.copy(componentState = earDetectionResponsePacket.componentStates) }
            }

            MessageOpcode.CONVERSATION_AWARENESS -> {
                if (packet.size < 10) return
                device.updateState { it.copy(conversationAwarenessState = packet[9].toInt()) }
            }

            MessageOpcode.BUDDY_COMMAND -> {
                val packet = RTBuddyPacket.parse(packet)

                val rtBuddyPayload = packet.rtBuddyPayload

                rtBuddyManager?.handlePacket(packet)

                when (rtBuddyPayload.descriptor) {
                    RTBuddyDescriptor.SENSOR_DATA_WX -> {
                        val sensorDataWxBuddyPayload = rtBuddyPayload as SensorDataWxBuddyPayload
                        val data = sensorDataWxBuddyPayload.data

                        if (data.hasSensorDescriptor()) {
                            RtBuddyHeadTracking.discover(packet.rawPacket)?.let { service ->
                                motion?.let { stream ->
                                    stream.discover(service)
                                    updatePreviewState(stream)
                                }
                            }
                        }
                        handleSensorData(data)
                    } else -> {
                        Log.d(TAG, "Unhandled descriptor: ${rtBuddyPayload.descriptor}")
                    }
                }

            }

            MessageOpcode.MAGIC_KEYS_RESPONSE -> {
                val packet = MagicKeyResponsePacket.parse(packet)

                device.updateState { it.copy(magicKeys = it.magicKeys + packet.magicKeys) }
            }

            MessageOpcode.STEM_PRESS -> {
                val packet = StemPressPacket.parse(packet)
                val source = sessionId
                val received = android.os.SystemClock.elapsedRealtime()

                connectionScope?.launch {
                    device.emitEvent(
                        AppleEvent.StemPress(
                            session = source, receivedAt = received,
                            pressType = packet.stemPressType,
                            bud = packet.stemPressBud
                        )
                    )
                }

            }

            MessageOpcode.AUDIO_SOURCE -> {
                try {
                    val packet = AudioSourcePacket.parse(packet)

                    device.updateState { it.copy(audioSource = packet.audioSource) }
                } catch (e: Exception) {
                    Log.w(TAG, "Invalid audio source report")
                }
            }

            MessageOpcode.CONNECTED_DEVICES -> {
                try {
                    val packet = ConnectedDevicesPacket.parse(packet)

                    device.updateState { it.copy(connectedDevices = packet.connectedDevices) }
                } catch (e: Exception) {
                    Log.w(TAG, "Invalid connected devices report")
                }
            }

            MessageOpcode.SMART_ROUTING_RESPONSE -> {
                val packetString = packet.decodeToString()
                val sender =
                    packet.sliceArray(6..11).reversedArray().joinToString(":") { "%02X".format(it) }

                if ("iPad" in packetString) {
                    device.state.value.connectedDevices.find { it.macAddress.value == sender }?.type = "iPad"
                } else if ("Mac" in packetString) {
                    device.state.value.connectedDevices.find { it.macAddress.value == sender }?.type = "Mac"
                } else if ("iPhone" in packetString) { // not sure if this is it - don't have an iphone
                    device.state.value.connectedDevices.find { it.macAddress.value == sender }?.type = "iPhone"
                } else if ("Linux" in packetString) {
                    device.state.value.connectedDevices.find { it.macAddress.value == sender }?.type = "Linux"
                } else if ("Android" in packetString) {
                    device.state.value.connectedDevices.find { it.macAddress.value == sender }?.type = "Android"
                }
                if (packetString.contains("SetOwnershipToFalse")) {
                    connectionScope?.launch {
                        device.emitEvent(
                            AppleEvent.OwnershipToFalseRequest(
                                sender = sender,
                                reverseTapped = packetString.contains("ReverseBannerTapped")
                            )
                        )
                    }
                }
                if (packetString.contains("ShowNearbyUI")) {
                    connectionScope?.launch {
                        device.emitEvent(
                            AppleEvent.ShowNearbyUi(
                                sender = sender
                            )
                        )
                    }
                }

            }

            MessageOpcode.HEADPHONE_ACCOMMODATION -> {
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

                val eqOnMedia = (packet[10] == 0x01.toByte())
                val eqOnPhone = (packet[11] == 0x01.toByte())
                // there are 4 eqs. i am not sure what those are for, maybe all 4 listening modes, or maybe phone+media left+right, but then there shouldn't be another flag for phone/media visible. just directly the EQ... weird.
                // the EQs are little endian floats
                val eq1 = ByteBuffer.wrap(packet, 12, 32).order(ByteOrder.LITTLE_ENDIAN).asFloatBuffer()

                // for now, taking just the first EQ
                val eqData = FloatArray(8) { i -> eq1.get(i) }

                if (eqData.any { !it.isFinite() }) return

                device.updateState {
                    it.copy(
                        headphoneAccommodation = eqData,
                        headphoneAccommodationEnabledForMedia = eqOnMedia,
                        headphoneAccommodationEnabledForPhone = eqOnPhone,
                    )
                }
            }

            MessageOpcode.INFORMATION -> {
                val informationPacket = InformationPacket.parse(packet).also(::acknowledge)

                device.updateMetadata { informationPacket.metadata }
            }

            MessageOpcode.CUSTOM_EQ -> {
                try {
                    val customEqPacket = CustomEqPacket.parse(packet)

                    val customEq = customEqPacket.customEq

                    device.updateState { it.copy(customEq = customEq) }
                } catch (e: Exception) {
                    Log.e(TAG, "Failed to parse custom EQ packet", e)
                }
            }

            MessageOpcode.MICROPHONE_STREAM -> {
                try {
                    MicrophoneFrame.parsePacket(packet).forEach { frame ->
                        recordings.frame(frame)
                    }
                } catch (e: Exception) {
                    Log.e(TAG, "Failed to parse microphoneState packet", e)
                }
            }

            else -> Unit
        }
    }

    /** Validate again under the writer lock, since the accessory may have reconnected. */
    fun selectListeningMode(
        mode: Int,
        session: Long,
        cycleFrom: Int? = null,
        stillRequested: () -> Boolean = { true }
    ): Boolean = synchronized(writeLock) {
        val owner = socket ?: return false
        val target = listeningTarget(device.macAddress, sessionId, device.metadata.value, device.state.value)
        if (target.sessionId != session || mode !in target.modes ||
            (cycleFrom != null && target.current != cycleFrom) ||
            device.connectionState.value != ConnectionState.CONNECTED || !stillRequested()) return false
        val identifier = ControlCommandIdentifier.LISTENING_MODE
        this.session.supersede(identifier)
        writeControl(identifier, byteArrayOf(mode.toByte()), owner)
    }

    private fun enqueue(expected: Long, slider: Any? = null, send: (BluetoothSocket) -> Unit) {
        val queue = uiWrites ?: return
        val accepted = queue.offer(expected, slider) {
            synchronized(writeLock) {
                val owner = socket ?: return@synchronized
                if (sessionId == expected && device.connectionState.value == ConnectionState.CONNECTED) send(owner)
            }
        }
        if (!accepted) Log.w(TAG, "Dropped an expired or excess UI command")
    }

    /** Slider updates can supersede each other. Distinct actions stay in user order. */
    fun queueControl(
        id: ControlCommandIdentifier,
        value: ByteArray,
        expected: Long = sessionId,
        permitted: () -> Boolean = { true },
    ) {
        val bytes = value.copyOf()
        val slider = when (id) {
            ControlCommandIdentifier.AUTO_ANC_STRENGTH, ControlCommandIdentifier.CHIME_VOLUME -> id
            else -> null
        }
        enqueue(expected, slider) { owner ->
            if (!permitted()) return@enqueue
            if (id == ControlCommandIdentifier.LISTENING_MODE) {
                selectListeningMode(bytes.singleOrNull()?.toInt() ?: return@enqueue, expected)
                return@enqueue
            }
            if (id == ControlCommandIdentifier.AUTO_ANC_STRENGTH) {
                val target = listeningTarget(device.macAddress, expected, device.metadata.value, device.state.value)
                if (4 !in target.modes || (bytes.singleOrNull()?.toInt() ?: -1) !in 0..100) return@enqueue
            }
            session.supersede(id)
            writeControl(id, bytes, owner)
        }
    }

    internal fun toggleListeningMode(bit: Int) {
        val expected = sessionId
        enqueue(expected) { owner ->
            val id = ControlCommandIdentifier.LISTENING_MODE_CONFIGS
            val state = device.state.value
            val mask = state.controlStates[id]?.firstOrNull()?.toInt() ?: return@enqueue
            val target = listeningTarget(device.macAddress, expected, device.metadata.value, state)
            val changed = toggledListeningMask(mask, bit, target.modes) ?: return@enqueue
            session.supersede(id)
            writeControl(id, byteArrayOf(changed.toByte()), owner)
        }
    }

    fun setHearingEnabled(enabled: Boolean, expected: Long, permitted: () -> Boolean): Boolean = synchronized(writeLock) {
        val owner = socket ?: return false
        if (expected != sessionId || device.connectionState.value != ConnectionState.CONNECTED || !permitted()) return false
        val value: Byte = if (enabled) 1 else 2
        val aid = ControlCommandIdentifier.HEARING_AID
        val assist = ControlCommandIdentifier.HEARING_ASSIST_CONFIG
        session.supersede(aid)
        session.supersede(assist)
        writeControl(aid, byteArrayOf(1, value), owner) && writeControl(assist, byteArrayOf(value), owner)
    }

    fun sendControlCommand(identifier: Byte, value: ByteArray): Boolean = synchronized(writeLock) {
        val id = ControlCommandIdentifier.fromByte(identifier) ?: return false
        val owner = socket ?: return false
        session.supersede(id)
        writeControl(id, value.copyOf(), owner)
    }

    private fun writeControl(id: ControlCommandIdentifier, value: ByteArray, owner: BluetoothSocket): Boolean {
        val packet = ControlCommandPacket.create(ControlCommand(id, value))
        if (!sendPacket(packet, owner)) return false
        synchronized(lifecycleLock) {
            if (socket !== owner) return false
            device.updateState { it.copy(controlStates = it.controlStates + (id to value)) }
        }
        return true
    }

    fun sendControlCommand(identifier: Byte, value: Byte): Boolean = sendControlCommand(identifier, byteArrayOf(value))
    fun sendControlCommand(identifier: Byte, value: Boolean): Boolean = sendControlCommand(identifier, if (value) byteArrayOf(0x01) else byteArrayOf(0x02))
    fun sendControlCommand(identifier: Byte, value: Int): Boolean = sendControlCommand(identifier, byteArrayOf(value.toByte()))

    private fun sendRequestMagicKeys(owner: BluetoothSocket, type: Byte): Boolean {
        Log.d(TAG, "Requesting proximity keys of type: ${type.toString(16)}")

        val payload = byteArrayOf(type, 0x00)

        val packet = AACPPacket.createUnknownPacket(
            MessageOpcode.MAGIC_KEYS_REQUEST,
            payload
        )

        return sendPacket(packet, owner)
    }

    private fun sendNotificationRequest(owner: BluetoothSocket): Boolean {
        // note to self #1: third byte is 0xfd when ear detection is disabled
        // note to self #2: this can be sent any time, not just at the start of the aacp connection
        val payload = byteArrayOf(0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte())
        val packet = AACPPacket.createUnknownPacket(
            MessageOpcode.REQUEST_NOTIFICATIONS,
            payload
        )

        return sendPacket(packet, owner)
    }

    // todo: implement adaptive volume
    private fun sendSourceFeatureCapabilities(owner: BluetoothSocket): Boolean {
        val payload = byteArrayOf(0xd7.toByte(), 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00)
        val packet = AACPPacket.createUnknownPacket(
            opcode = MessageOpcode.SOURCE_FEATURE_CAPABILITIES,
            payload
        )
        return sendPacket(packet, owner)
    }

    private fun connectService4(owner: BluetoothSocket): Boolean {
        val payload = byteArrayOf(0x03, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00)
        val packet = AACPPacket.createUnknownPacket(
            type = AACPPacketType.CONNECT,
            opcode = ConnectOpcode.SOMETHING,
            payload = payload,
        )

        return sendPacket(packet, owner)
    }

    private var heartRateService: SensorServiceType? = null

    fun setHeartRateMonitoring(enabled: Boolean, expected: Long): Boolean = synchronized(writeLock) {
        val sensors: RTBuddyManager
        val service: SensorServiceType
        synchronized(lifecycleLock) {
            if (expected != sessionId || device.connectionState.value != ConnectionState.CONNECTED) return false
            sensors = rtBuddyManager ?: return false
            val metadata = device.metadata.value
            if (enabled && !metadata.model.supportsHeartRate()) return false
            if (enabled == (heartRateService != null)) return true
            service = heartRateService ?: if ((metadata.firmwareMajor ?: 8) >= 9) {
                SensorServiceType.HEARTRATE_COMMAND
            } else SensorServiceType.HEARTRATE
            if (!enabled) {
                // Stop local collection immediately, even if the accessory fails to accept the write.
                heartRateService = null
                device.updateState { it.copy(hrmState = BuddyState.INACTIVE, currentHeartRate = null) }
            }
        }
        val accepted = sensors.setSensorServiceReportInterval(service, if (enabled) 1.seconds else Duration.ZERO)
        synchronized(lifecycleLock) {
            if (rtBuddyManager !== sensors || sessionId != expected || !accepted) return false
            if (enabled) {
                heartRateService = service
                device.updateState { it.copy(hrmState = BuddyState.WAITING, currentHeartRate = null) }
            }
            true
        }
    }

    fun expireHeartRate(sample: HeartRateSample) {
        device.updateState { it.expireHeartRate(sample) }
    }

    fun sendRename(name: String, expected: Long): Boolean = synchronized(writeLock) {
        val owner = socket ?: return false
        if (expected != sessionId || device.connectionState.value != ConnectionState.CONNECTED ||
            renameProblem(name) != null) return false
        val packet = RenamePacket.create(name)
        if (!sendPacket(packet, owner)) return false
        synchronized(lifecycleLock) {
            if (socket !== owner) return false
            device.updateMetadata { it.copy(name = name) }
        }
        return true
    }

    fun sendMediaInformationNewDevice(selfMacAddress: String, targetMacAddress: String): Boolean {
        if (selfMacAddress.length != 17 || !selfMacAddress.matches(Regex("([0-9A-Fa-f]{2}:){5}[0-9A-Fa-f]{2}")) || targetMacAddress.length != 17 || !targetMacAddress.matches(
                Regex("([0-9A-Fa-f]{2}:){5}[0-9A-Fa-f]{2}")
            )
        ) {
            return false
        }

        val buffer = ByteBuffer.allocate(116)

        buffer.put(
            targetMacAddress.split(":").map { it.toInt(16).toByte() }.toByteArray().reversedArray()
        )
        buffer.put(byteArrayOf(0x6C, 0x00))
        buffer.put(byteArrayOf(0x01, 0xE5.toByte(), 0x4A))
        buffer.put("playingApp".toByteArray())
        buffer.put(0x42)
        buffer.put("NA".toByteArray())
        buffer.put(0x52)
        buffer.put("hostStreamingState".toByteArray())
        buffer.put(0x42)
        buffer.put("NO".toByteArray())
        buffer.put(0x49)
        buffer.put("btAddress".toByteArray())
        buffer.put(0x51)
        buffer.put(selfMacAddress.toByteArray())
        buffer.put(0x46)
        buffer.put("btName".toByteArray())
        buffer.put(0x47)
        buffer.put("Android".toByteArray())
        buffer.put(0x58)
        buffer.put("otherDevice".toByteArray())
        buffer.put("AudioCategory".toByteArray())
        buffer.put(byteArrayOf(0x30, 0x64))

        val packet = AACPPacket.createUnknownPacket(
            opcode = MessageOpcode.SMART_ROUTING,
            payload = buffer.array()
        )

        return sendPacket(packet)
    }

    fun sendHijackRequest(selfMacAddress: String): Boolean {
        if (selfMacAddress.length != 17 || !selfMacAddress.matches(Regex("([0-9A-Fa-f]{2}:){5}[0-9A-Fa-f]{2}"))) {
            return false
        }
        var success = false
        for (connectedDevice in device.state.value.connectedDevices) {
            if (connectedDevice.macAddress.value != selfMacAddress) {
                success = sendPacket(createHijackRequestPacket(connectedDevice.macAddress.value)) || success
            }
        }
        return success
    }

    fun createHijackRequestPacket(targetMacAddress: String): AACPPacket {
        val buffer = ByteBuffer.allocate(106)
        buffer.put(
            targetMacAddress.split(":").map { it.toInt(16).toByte() }.toByteArray().reversedArray()
        )
        buffer.put(byteArrayOf(0x62, 0x00))
        buffer.put(byteArrayOf(0x01, 0xE5.toByte()))
        buffer.put(0x4A)
        buffer.put("localscore".toByteArray())
        buffer.put(byteArrayOf(0x30, 0x64))
        buffer.put(0x46)
        buffer.put("reason".toByteArray())
        buffer.put(0x48)
        buffer.put("Hijackv2".toByteArray())
        buffer.put(0x51)
        buffer.put("audioRoutingScore".toByteArray())
        buffer.put(byteArrayOf(0x31, 0x2D, 0x01, 0x5F))
        buffer.put("audioRoutingSetOwnershipToFalse".toByteArray())
        buffer.put(0x01)
        buffer.put(0x4B)
        buffer.put("remotescore".toByteArray())
        buffer.put(0xA5.toByte())

        val packet = AACPPacket.createUnknownPacket(
            opcode = MessageOpcode.SMART_ROUTING,
            payload = buffer.array()
        )

        return packet
    }

    fun sendMediaInformataion(selfMacAddress: String, streamingState: Boolean = false): Boolean {
        if (selfMacAddress.length != 17 || !selfMacAddress.matches(Regex("([0-9A-Fa-f]{2}:){5}[0-9A-Fa-f]{2}"))) {
            // throw IllegalArgumentException("MAC address must be 6 bytes")
            return false
        }
        val targetMac = device.state.value.connectedDevices.find { it.macAddress.value != selfMacAddress }?.macAddress
        if (targetMac == null) {
            Log.w(TAG, "Cannot send Media Information packet: No connected device found")
            return false
        }

        val buffer = ByteBuffer.allocate(138)
        buffer.put(
            targetMac.value.split(":").map { it.toInt(16).toByte() }.toByteArray().reversedArray()
        )
        buffer.put(
            byteArrayOf(
                0x82.toByte(), // related to the length
                0x00
            )
        )
        buffer.put(byteArrayOf(0x01, 0xE5.toByte(), 0x4A)) // unknown, constant
        buffer.put("PlayingApp".toByteArray())
        buffer.put(byteArrayOf(0x56)) // 'V', seems like an identifier or a separator
        buffer.put("com.google.ios.youtube".toByteArray()) // package name, hardcoding for now, aforementioned reason
        buffer.put(byteArrayOf(0x52)) // 'R'
        buffer.put("HostStreamingState".toByteArray())
        buffer.put(byteArrayOf(0x42)) // 'B'
        buffer.put((if (streamingState) "YES" else "NO").toByteArray()) // streaming state
        buffer.put(0x49) // 'I'
        buffer.put("btAddress".toByteArray()) // self MAC
        buffer.put(0x51) // 'Q'
        buffer.put(selfMacAddress.toByteArray()) // self MAC
        buffer.put("btName".toByteArray()) // self name
        buffer.put(0x47) // 'D'
        buffer.put("Android".toByteArray()) // if set to iPad, shows "Moved to iPad", but most likely we're running on a phone. setting to anything else of the same length will show iPhone instead.
        buffer.put(0x58) // 'X'
        buffer.put("otherDevice".toByteArray())
        buffer.put("AudioCategory".toByteArray())
        buffer.put(byteArrayOf(0x31, 0x2D, 0x01))

        val packet = AACPPacket.createUnknownPacket(
            opcode = MessageOpcode.SMART_ROUTING,
            payload = buffer.array()
        )

        return sendPacket(packet)
    }

    fun sendSmartRoutingShowUI(selfMacAddress: String): Boolean {
        if (selfMacAddress.length != 17 || !selfMacAddress.matches(Regex("([0-9A-Fa-f]{2}:){5}[0-9A-Fa-f]{2}"))) {
            // throw IllegalArgumentException("MAC address must be 6 bytes")
            return false
        }

        val targetMac = device.state.value.connectedDevices.find { it.macAddress.value != selfMacAddress }?.macAddress
        if (targetMac == null) {
            Log.w(TAG, "Cannot send Smart Routing Show UI packet: No connected device found")
            return false
        }

        val buffer = ByteBuffer.allocate(134)
        buffer.put(
            targetMac.value.split(":").map { it.toInt(16).toByte() }.toByteArray().reversedArray()
        )
        buffer.put(byteArrayOf(0x7E, 0x00))
        buffer.put(byteArrayOf(0x01, 0xE6.toByte(), 0x5B))
        buffer.put("SmartRoutingKeyShowNearbyUI".toByteArray())
        buffer.put(0x01) // separator?
        buffer.put(0x4A)
        buffer.put("localscore".toByteArray())
        buffer.put(0x31, 0x2D)
        buffer.put(0x01)
        buffer.put(0x46)
        buffer.put("reasonHhijackv2".toByteArray())
        buffer.put(0x51.toByte())
        buffer.put("audioRoutingScore".toByteArray())
        buffer.put(0xA2.toByte())
        buffer.put(0x5F)
        buffer.put("audioRoutingSetOwnershipToFalse".toByteArray())
        buffer.put(0x01)
        buffer.put(0x4B)
        buffer.put("remotescore".toByteArray())
        buffer.put(0xA2.toByte())

        val packet = AACPPacket.createUnknownPacket(
            opcode = MessageOpcode.SMART_ROUTING,
            payload = buffer.array()
        )

        return sendPacket(packet)
    }

    fun sendHijackReversed(selfMacAddress: String): Boolean {
        var success = false
        for (connectedDevice in device.state.value.connectedDevices) {
            if (connectedDevice.macAddress.value != selfMacAddress) {
                success = sendPacket(createHijackReversedPacket(connectedDevice.macAddress.value)) || success
            }
        }
        return success
    }

    fun createHijackReversedPacket(targetMacAddress: String): AACPPacket {
        val buffer = ByteBuffer.allocate(97)
        buffer.put(
            targetMacAddress.split(":").map { it.toInt(16).toByte() }.toByteArray().reversedArray()
        )
        buffer.put(byteArrayOf(0x59, 0x00))
        buffer.put(byteArrayOf(0x01, 0xE3.toByte()))
        buffer.put(0x5F)
        buffer.put("audioRoutingSetOwnershipToFalse".toByteArray())
        buffer.put(0x01)
        buffer.put(0x59)
        buffer.put("audioRoutingShowReverseUI".toByteArray())
        buffer.put(0x01)
        buffer.put(0x46)
        buffer.put("reason".toByteArray())
        buffer.put(0x53)
        buffer.put("ReverseBannerTapped".toByteArray())

        val packet = AACPPacket.createUnknownPacket(
            opcode = MessageOpcode.SMART_ROUTING,
            payload = buffer.array()
        )

        return packet
    }

    fun sendAddTiPiDevice(selfMacAddress: String, targetMacAddress: String): Boolean {
        if (selfMacAddress.length != 17 || !selfMacAddress.matches(Regex("([0-9A-Fa-f]{2}:){5}[0-9A-Fa-f]{2}")) || targetMacAddress.length != 17 || !targetMacAddress.matches(
                Regex("([0-9A-Fa-f]{2}:){5}[0-9A-Fa-f]{2}")
            )
        ) {
            // throw IllegalArgumentException("MAC address must be 6 bytes")
            return false
        }

        val buffer = ByteBuffer.allocate(90)
        buffer.put(
            targetMacAddress.split(":").map { it.toInt(16).toByte() }.toByteArray().reversedArray()
        )
        buffer.put(byteArrayOf(0x52, 0x00))
        buffer.put(byteArrayOf(0x01, 0xE5.toByte()))
        buffer.put(0x48) // 'H'
        buffer.put("idleTime".toByteArray())
        buffer.put(byteArrayOf(0x08, 0x47))
        buffer.put("newTipi".toByteArray())
        buffer.put(byteArrayOf(0x01, 0x49))
        buffer.put("btAddress".toByteArray())
        buffer.put(0x51)
        buffer.put(selfMacAddress.toByteArray())
        buffer.put(0x46)
        buffer.put("btName".toByteArray())
        buffer.put(0x47)
        buffer.put("Android".toByteArray())
        buffer.put(0x50)
        buffer.put("nearbyAudioScore".toByteArray())
        buffer.put(byteArrayOf(0x0E))

        val packet = AACPPacket.createUnknownPacket(
            opcode = MessageOpcode.SMART_ROUTING,
            payload = buffer.array()
        )

        return sendPacket(packet)
    }

    fun sendRawGesturesConfig(
        singlePressCustomized: Boolean = false,
        doublePressCustomized: Boolean = false,
        triplePressCustomized: Boolean = false,
        longPressCustomized: Boolean = false
    ): Boolean {
        val value = (
            (if (singlePressCustomized) 0x01 else 0) or
            (if (doublePressCustomized) 0x02 else 0) or
            (if (triplePressCustomized) 0x04 else 0) or
            (if (longPressCustomized) 0x08 else 0)
        ).toByte()

        return sendControlCommand(
            ControlCommandIdentifier.RAW_GESTURES_CONFIG.value, value
        )
    }

    fun sendPhoneMediaEQ(eq: FloatArray, phone: Byte = 0x02.toByte(), media: Byte = 0x02.toByte()) {
        if (eq.size != 8) throw IllegalArgumentException("EQ must be 8 floats")
        val header = byteArrayOf(
            0x84.toByte(),
            0x00.toByte(),
            0x02.toByte(),
            0x02.toByte(),
            phone,
            media
        )
        val buffer = ByteBuffer.allocate(128).order(ByteOrder.LITTLE_ENDIAN)
        for (block in 0..3) {
            for (i in 0..7) {
                buffer.putFloat(eq[i])
            }
        }

        val payload = header + buffer.array()

        val packet = AACPPacket.createUnknownPacket(
            opcode = MessageOpcode.HEADPHONE_ACCOMMODATION,
            payload = payload
        )

        sendPacket(packet)

        device.updateState {
            it.copy(
                headphoneAccommodation = eq.copyOf(),
                headphoneAccommodationEnabledForMedia = media == 0x01.toByte(),
                headphoneAccommodationEnabledForPhone = phone == 0x01.toByte()
            )
        }
    }

    private fun sendCountryCode(owner: BluetoothSocket) {
        val payload = byteArrayOf(
            0x00, 0xFF.toByte(),
            0xFF.toByte(), 0xFF.toByte(),
            0xFF.toByte(), 0xFF.toByte(),
            0xFF.toByte(), 0xFF.toByte(),
        )

        val packet = AACPPacket.createUnknownPacket(
            opcode = MessageOpcode.SET_COUNTRY_CODE,
            payload = payload
        )

        sendPacket(packet, owner)
    }

    internal fun disconnect(expected: Long? = null): Boolean = synchronized(lifecycleLock) {
        if (expected != null && (expected != sessionId || device.connectionState.value != ConnectionState.CONNECTED)) {
            return false
        }
        val previous = socket
        socket = null
        sessionId = nextControlSession()
        device.updateConnectionState(if (expected != null) ConnectionState.DISCONNECTING else ConnectionState.DISCONNECTED)
        device.att.disconnect()
        uiWrites = null
        connectionScope?.cancel()
        connectionScope = null
        motion = null
        rtBuddyManager = null
        heartRateService = null
        device.resetMotion()
        ticket?.let(health::controlClosed)
        ticket = null
        session.close()
        diagnostics.clear()
        recordings.disconnected()
        try {
            previous?.close()
        } catch (e: Exception) {
            Log.e(TAG, "Error closing socket", e)
        }
        device.updateState {
            it.copy(
                battery = it.battery.map { battery ->
                    battery.copy(
                        status = BatteryStatus.DISCONNECTED
                    )
                }.toSet(),
                connectedDevices = emptyList(),
                componentState = emptySet(),
                conversationAwarenessState = 0,
                characteristics = emptyMap(),
                controlStates = emptyMap(),
                headTrackingState = BuddyState.INACTIVE,
                hrmState = BuddyState.INACTIVE,
                currentHeartRate = null
            )
        }
        true
    }

    internal fun updateCustomEq(slider: Boolean, transform: (CustomEq) -> CustomEq) {
        enqueue(sessionId, if (slider) CustomEq::class else null) { owner ->
            sendCustomEq(transform(device.state.value.customEq), owner)
        }
    }

    private fun sendCustomEq(customEq: CustomEq, owner: BluetoothSocket): Boolean {
        val payload = customEq.toAACPPayload()

        val packet = AACPPacket.createUnknownPacket(
            opcode = MessageOpcode.CUSTOM_EQ,
            payload = payload
        )

        if (!sendPacket(packet, owner)) return false
        synchronized(lifecycleLock) {
            if (socket !== owner) return false
            device.updateState { it.copy(customEq = customEq) }
        }
        return true
    }

    private val recordings = RecordingStream { recording, microphone ->
        device.updateState { it.copy(recordingState = recording, microphoneState = microphone) }
    }
    val recordingInputs get() = recordings.inputs

    fun startRecording(output: Recording, expected: Long): Boolean = synchronized(writeLock) {
        val (owner, input) = synchronized(lifecycleLock) {
            if (device.connectionState.value != ConnectionState.CONNECTED || sessionId != expected) return false
            val current = socket ?: return false
            current to (recordings.reserve(output, expected) ?: return false)
        }
        val started = requestMicrophoneStream(owner)
        val accepted = synchronized(lifecycleLock) {
            recordings.accept(input, started && socket === owner && sessionId == expected)
        }
        if (!accepted && started) endMicrophoneStream(owner)
        accepted
    }

    fun recordingProgress(input: RecordingInput, state: MicrophoneState) = recordings.progress(input, state)

    fun stopRecording(id: String, expected: Long): Unit = synchronized(writeLock) {
        val owner = socket ?: return
        if (expected != sessionId) return
        val input = recordings.stop(id, expected) ?: return
        if (!endMicrophoneStream(owner)) input.error = RecordingError.STOP
        if (socket === owner && sessionId == expected) device.reconnectA2dp()
    }

    fun recordingFinished(input: RecordingInput, error: RecordingError?) = synchronized(writeLock) {
        // A failed decoder, timeout or full queue must also release the microphone.
        stopRecording(input.recording.uuid.toString(), input.session)
        recordings.complete(input, error)
    }

    private fun requestMicrophoneStream(owner: BluetoothSocket): Boolean {
        val payload = byteArrayOf(
            0x00, 0x00,
            0x09, 0x00, // length
            0x00, 0x01,
            0x82.toByte(), 0x00,
            0x00, 0x00,
            0x04, 0x96.toByte(),
            0x00
        )

        val packet = AACPPacket.createUnknownPacket(
            opcode = MessageOpcode.MICROPHONE_STREAM,
            payload = payload
        )

        return sendPacket(packet, owner)
    }

    private fun endMicrophoneStream(owner: BluetoothSocket): Boolean {
        val payload = byteArrayOf(
            0x00, 0x00,
            0x02, 0x00, // length
            0x03, 0x01
        )

        val packet = AACPPacket.createUnknownPacket(
            opcode = MessageOpcode.MICROPHONE_STREAM,
            payload = payload
        )

        return sendPacket(packet, owner)
    }

    fun parseCapabilitiesResponse(packet: ByteArray): Set<CapabilityEntry> {
        require(packet.size >= 7) { "Packet too short" }
        require(packet[4] == MessageOpcode.CAPABILITIES.value) {
            "Not a capabilities packet"
        }

        var offset = 6
        val capabilityCount = packet[offset++].toInt() and 0xFF

        val capabilities = mutableSetOf<CapabilityEntry>()

        repeat(capabilityCount) {
            if (offset >= packet.size) {
                throw IllegalArgumentException("Unexpected end of packet")
            }

            val capabilityId = packet[offset++]
            val capability = Capability.fromByte(capabilityId)
                ?: throw IllegalArgumentException(
                    "Unknown capability 0x%02X".format(capabilityId.toInt() and 0xFF)
                )

            if (offset + capability.valueSize > packet.size) {
                throw IllegalArgumentException("Truncated packet")
            }

            capabilities += CapabilityEntry(
                capability,
                packet.copyOfRange(offset, offset + capability.valueSize)
            )

            offset += capability.valueSize
        }

        return capabilities
    }

    private fun handleSensorData(data: SensorDataWX) {
        if (data.hasCommand()) {
            val stream = motion
            if (stream?.accepts(data.command.serviceValue) == true) {
                val payload = data.command.payload.toByteArray()
                val settings = device.settings.value
                val threshold = settings.postureAlertThreshold.takeIf {
                    settings.postureAlertEnabled && stream.previewState != BuddyState.INACTIVE
                }
                if (device.headTracking.updateFromPayload(payload, threshold)) {
                    stream.received()
                    updatePreviewState(stream)
                }
                return
            }
            when (data.command.service) {
                SensorServiceType.HEARTRATE,
                SensorServiceType.HEARTRATEv2 -> {
                    if (heartRateService == null) return
                    val payload = data.command.payload.toByteArray()
                    val timestamp = Clock.System.now()
                    device.updateState { it.withHeartRateReport(payload, timestamp) }
                }
                else -> Unit
            }
        }
    }
}
