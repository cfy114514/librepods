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

import me.kavishdevar.librepods.data.HealthAudioProfile
import me.kavishdevar.librepods.data.HealthProfileEvidence
import me.kavishdevar.librepods.data.hasActiveCall
import me.kavishdevar.librepods.core.bluetooth.aacp.packet.RoutingReply
import me.kavishdevar.librepods.core.bluetooth.aacp.packet.SmartRouting
import me.kavishdevar.librepods.core.bluetooth.aacp.types.AudioSource
import me.kavishdevar.librepods.core.bluetooth.aacp.packet.renameProblem
import me.kavishdevar.librepods.data.toggledListeningMask
import me.kavishdevar.librepods.data.SharedListeningModes
import me.kavishdevar.librepods.core.devices.AirPodsModel
import me.kavishdevar.librepods.core.devices.ModelReport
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
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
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
import me.kavishdevar.librepods.core.data.RawGestures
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
import me.kavishdevar.librepods.core.devices.Battery
import me.kavishdevar.librepods.core.devices.mergeAacpReadings
import me.kavishdevar.librepods.core.devices.withControl
import me.kavishdevar.librepods.core.devices.BatteryStatus
import me.kavishdevar.librepods.core.devices.DeviceComponent
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.time.Clock
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

class AACPManager(
    private val device: AppleDevice,
    private val startupDispatcher: CoroutineDispatcher = Dispatchers.IO
) {
    private val TAG = "AACPManager"
    private val diagnostics = ControlDiagnostics()
    private val updateCheck = ControlUpdateCheck(android.os.SystemClock::elapsedRealtime)
    val controlUpdates = updateCheck.updates
    val controlRecovery = updateCheck.recovery
    private val modeChanges = ListeningChanges(android.os.SystemClock::elapsedRealtime)
    val listeningChange = modeChanges.changes
    val packetTrace = diagnostics.packets
    val firstResponse = diagnostics.firstResponse
    // firstResponse records the first success over the device lifetime. Settings
    // that change physical controls must wait for evidence from this socket.
    private val responding = MutableStateFlow<Long?>(null)
    val respondingSession = responding.asStateFlow()

    fun setPacketTracing(enabled: Boolean) = diagnostics.configure(enabled)

    private fun acknowledge(packet: AACPPacket) {
        if (diagnostics.record(packet)) {
            responding.value = sessionId
            ticket?.let { health.controlPacket(it) }
        }
    }

    // A second loss can retire an attempt without changing the visible DISCONNECTED state.
    private val _sessions = MutableStateFlow(nextControlSession())
    val sessions = _sessions.asStateFlow()
    val sessionId: Long get() = _sessions.value
    // Stable across the handshake, unlike sessionId. Invalidated as soon as a link is retired.
    @Volatile var linkId = sessionId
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

    /** Repeat only the notification subscription, never replay user settings or reconnect. */
    suspend fun requestControlUpdates(expected: Long, needHoldModes: Boolean = false): Boolean =
        checkedRequest(expected, if (needHoldModes) ControlRequest.HoldModes else ControlRequest.All)

    /** Null means read. A write leaves the previous report intact until the headphones reply. */
    suspend fun requestMicrophone(
        expected: Long, previous: MicrophoneMode?, choice: MicrophoneMode?
    ): Boolean = checkedRequest(expected, ControlRequest.Microphone(choice), previous)

    private suspend fun checkedRequest(
        expected: Long, target: ControlRequest, previous: MicrophoneMode? = null
    ): Boolean =
        withContext(Dispatchers.IO) {
            synchronized(lifecycleLock) {
                val owner = socket ?: return@synchronized false
                val scope = connectionScope ?: return@synchronized false
                val choice = (target as? ControlRequest.Microphone)?.choice
                fun valid() = sessionId == expected && socket === owner &&
                    device.connectionState.value == ConnectionState.CONNECTED &&
                    (choice == null || device.state.value.canSelectMicrophone(expected, previous, choice))
                if (!valid()) return@synchronized false
                val accepted = updateCheck.request(scope, expected, target) { begin ->
                    withWriter(false) {
                        val beforeWrite = { valid() && begin() }
                        when {
                            !valid() -> false
                            choice == null -> sendNotificationRequest(owner, beforeWrite)
                            else -> sendPacket(ControlCommandPacket.create(choice.command()), owner, beforeWrite)
                        }
                    }
                }
                // Solicited reports cannot establish that startup alone was sufficient.
                if (accepted) startup.collecting?.invalid()
                accepted
            }
        }

    fun profileChanged(profile: HealthAudioProfile, evidence: HealthProfileEvidence) {
        val selection = health.selection() ?: return
        health.profileChanged(selection, profile, evidence.state, evidence.observedAt)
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
    internal fun recordNearbyBattery(readings: Set<Battery>) = session.recordNearby(readings)
    val historyChanges = session.historyUpdates.map { Unit }
    fun historicalReadings(days: Int) = session.historicalReadings(days)
    val batterySessions = session.snapshots
    val sceneResults = session.results
    private val lifecycleLock = Any()
    private val startup = StartupProfile()
    @Volatile private var uiWrites: SessionWrites? = null

    fun applyScene(id: me.kavishdevar.librepods.data.ScenePresetId, premium: () -> Boolean) {
        synchronized(lifecycleLock) {
            val owner = socket ?: return
            val sceneSession = sessionId
            session.apply(id, premium) { identifier, value ->
                withWriter(false) scene@{
                    if (owner !== socket) return@scene false
                    // Scenes display their own per-setting confirmation.
                    if (identifier == ControlCommandIdentifier.LISTENING_MODE) modeChanges.clearFor(sceneSession)
                    writeControl(identifier, byteArrayOf(value.toByte()), owner)
                }
            }
        }
    }

    // BluetoothSocket.close() needs its own monitor to interrupt a blocked write.
    // Serialize packets on a private object scoped to one socket instead.
    private class Transport(val socket: BluetoothSocket) {
        val commands = Any()
    }
    @Volatile private var transport: Transport? = null
    private val socket get() = transport?.socket

    // Commands can involve several packets and state checks. Keep their ordering
    // on this connection even if a retired Bluetooth writer has yet to unwind.
    private inline fun <T> withWriter(stale: T, action: (BluetoothSocket) -> T): T {
        val channel = transport ?: return stale
        return synchronized(channel.commands) {
            if (channel !== transport || device.connectionState.value != ConnectionState.CONNECTED) stale
            else action(channel.socket)
        }
    }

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

    private suspend fun sendDelayedInitPackets(owner: BluetoothSocket, retry: Boolean): Boolean {
        val steps = listOf<() -> Boolean>(
            { connectService4(owner) }, { sendSourceFeatureCapabilities(owner) },
            {
                val sent = sendNotificationRequest(owner)
                if (sent && retry) synchronized(lifecycleLock) {
                    if (socket === owner) startup.retrySubscribed()
                }
                sent
            },
            { sendCountryCode(owner) },
            { sendRequestMagicKeys(owner, (MagicKeyType.IRK.value + MagicKeyType.ENC_KEY.value).toByte()) }
        )
        var complete = true
        for ((index, step) in steps.withIndex()) {
            if (index > 0) delay(200.milliseconds)
            val sent = withWriter(false) { current ->
                if (current !== owner || !owner.isConnected) return false
                step()
            }
            if (!sent) complete = false
        }
        return complete
    }

    private suspend fun initialize(owner: BluetoothSocket) {
        val first = sendDelayedInitPackets(owner, retry = false)
        delay(3.seconds)
        synchronized(lifecycleLock) {
            if (socket !== owner || !owner.isConnected || !startup.needsRetry(first)) return
        }
        val second = sendDelayedInitPackets(owner, retry = true)
        delay(3.seconds)
        synchronized(lifecycleLock) {
            if (socket === owner && owner.isConnected) startup.finishRetry(second)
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
            transport = Transport(owner)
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
            _sessions.value = nextControlSession()
            session.open()
            startup.begin()
            ticket = health.selection()?.let(health::controlOpened)
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
            connectionScope = scope
            modeChanges.open(sessionId, scope)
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
        scope.launch(startupDispatcher) { initialize(owner) }
        scope.launch {
            // Microphone reports can contain 16 access units in one 1,302-byte
            // packet. Their tails have no standalone header. Read the entire
            // L2CAP packet, even when Android reports an unknown receive size.
            val buffer = ByteArray(owner.maxReceivePacketSize.coerceIn(4096, 65_535))
            val frames = ControlFrames(
                nowMillis = android.os.SystemClock::elapsedRealtime,
                invalid = { startup.collecting?.invalid() }
            ) { packet ->
                if (socket === owner) {
                    try {
                        processPacket(packet)
                    } catch (e: Exception) {
                        startup.collecting?.invalid()
                        Log.w(TAG, "Invalid incoming packet (${e.javaClass.simpleName})")
                    }
                }
            }
            try {
                while (owner.isConnected && socket === owner) {
                    val count = owner.inputStream.read(buffer)
                    if (count <= 0) break
                    synchronized(lifecycleLock) {
                        if (socket !== owner) return@launch
                        frames.accept(buffer, count)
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

    private fun sendPacket(
        packet: AACPPacket, expected: BluetoothSocket?, beforeWrite: (() -> Boolean)? = null
    ): Boolean {
        try {
            val socket = expected ?: run {
                Log.e(TAG, "Can't send packet: Socket is null")
                return false
            }

            val channel = transport?.takeIf { it.socket === socket } ?: return false
            if (socket.isConnected) {
                synchronized(channel) {
                    if (this.socket !== socket) return false
                    val output = socket.outputStream
                    // The stream or a previous writer can block past a request's deadline.
                    if (this.socket !== socket || beforeWrite?.invoke() == false) return false
                    output.write(packet.rawPacket)
                    output.flush()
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
        val reports = startup.collecting
        if (!isControlMessage(packet)) {
            // Service connection acknowledgements have a separate header.
            if (packet.size < 6 || packet[0] == AACPPacketType.MESSAGE.value) reports?.invalid()
            return
        }
        val opcode = packet[4]
        reports?.opcodes?.add(opcode)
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
                if (capabilities.isEmpty()) reports?.invalid()
                reports?.let { window -> capabilities.mapTo(window.capabilities) { it.capability } }
                device.updateState { it.copy(capabilities = capabilities) }
            }

            MessageOpcode.BATTERY_INFO -> {
                val batteryPacket = BatteryInfoPacket.parse(packet).also(::acknowledge)
                reports?.battery(batteryPacket)
                session.record(batteryPacket.batteries, complete = batteryPacket.isCompleteReport)
                val cache = device.settings.value.cacheDisconnectedComponentBattery
                device.updateState { state ->
                    state.copy(battery = state.battery.mergeAacpReadings(batteryPacket.batteries, cache))
                }
            }

            MessageOpcode.CONTROL_COMMAND -> {
                val controlCommandPacket = ControlCommandPacket.parse(packet)
                val controlCommand = controlCommandPacket.controlCommand
                val valid = when (controlCommand.identifier) {
                    ControlCommandIdentifier.MIC_MODE -> MicrophoneMode.from(controlCommand) != null
                    ControlCommandIdentifier.LISTENING_MODE -> controlCommand.value.singleOrNull()?.toInt() in 1..4
                    else -> !controlCommand.identifier.isLevel || controlCommand.value.firstOrNull()?.toInt() in 0..100
                }
                if (!valid) {
                    // An invalid report cannot satisfy a refresh or justify a shorter startup.
                    reports?.invalid()
                    return
                }
                acknowledge(controlCommandPacket)
                reports?.commands?.add(controlCommand.identifier)
                controlCommand.value.firstOrNull()?.let { session.report(controlCommand.identifier, it) }

                val receivedAt = android.os.SystemClock.elapsedRealtime()
                device.updateState { it.withControl(controlCommand, sessionId, receivedAt) }
                if (controlCommand.identifier == ControlCommandIdentifier.LISTENING_MODE)
                    modeChanges.report(sessionId, controlCommand.value.single().toInt())
                updateCheck.report(sessionId, controlCommandPacket)
            }

            MessageOpcode.EAR_DETECTION -> {
                val earDetectionResponsePacket = EarDetectionResponsePacket.parse(packet, device.state.value.primaryComponent == DeviceComponent.LEFT).also(::acknowledge)

                device.updateState { it.copy(componentState = earDetectionResponsePacket.componentStates) }
            }

            MessageOpcode.CONVERSATION_AWARENESS -> {
                val level = ConversationLevel.decode(packet)
                if (level == null) {
                    reports?.invalid()
                    return
                }
                device.updateState { it.copy(conversationAwarenessState = level) }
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
                val duringCall = device.state.value.hasActiveCall()
                val settings = device.settings.value
                val model = device.metadata.value.model

                connectionScope?.launch {
                    // Do not reinterpret a buffered press using a newly selected action.
                    if (source != sessionId || settings !== device.settings.value ||
                        model != device.metadata.value.model) return@launch
                    device.emitEvent(
                        AppleEvent.StemPress(
                            session = source, receivedAt = received,
                            pressType = packet.stemPressType,
                            bud = packet.stemPressBud,
                            duringCall = duringCall
                        )
                    )
                }

            }

            MessageOpcode.AUDIO_SOURCE -> {
                val report = AudioSourcePacket.parse(packet)
                device.updateState { it.copy(audioSource = report.audioSource) }
            }

            MessageOpcode.CONNECTED_DEVICES -> {
                val report = ConnectedDevicesPacket.parse(packet)
                device.updateState { report.updatePeers(it) }
            }

            MessageOpcode.SMART_ROUTING_RESPONSE -> {
                val reply = RoutingReply.parse(packet) ?: run {
                    reports?.invalid()
                    return
                }
                device.updateState { it.copy(connectedDevices = reply.updateLabels(it.connectedDevices)) }
                if (reply.release) connectionScope?.launch {
                    device.emitEvent(AppleEvent.OwnershipToFalseRequest(reply.sender.value, reply.reverse))
                }
                if (reply.showNearby) connectionScope?.launch {
                    device.emitEvent(AppleEvent.ShowNearbyUi(reply.sender.value))
                }
            }

            MessageOpcode.HEADPHONE_ACCOMMODATION -> {
                if (packet.size != 140) {
                    reports?.invalid()
                    Log.w(
                        TAG,
                        "Received HEADPHONE_ACCOMMODATION packet of unexpected size: ${packet.size}, expected 140"
                    )
                    return
                }
                if (packet[6] != 0x84.toByte()) {
                    reports?.invalid()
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
                val informationPacket = InformationPacket.parse(packet)

                reports?.identify(informationPacket.metadata)
                device.updateMetadata(informationPacket::applyTo)
                val report = ModelReport(sessionId, informationPacket.metadata.modelNumber)
                device.updateState { if (it.modelReport == report) it else it.copy(modelReport = report) }
                acknowledge(informationPacket)
            }

            MessageOpcode.CUSTOM_EQ -> {
                try {
                    val curve = CustomEqPacket.parse(packet).customEq
                    if (curve.state !in 1..2) {
                        reports?.invalid()
                        return
                    }
                    device.updateState { it.copy(customEq = curve, requestedEq = null) }
                } catch (e: Exception) {
                    reports?.invalid()
                    Log.e(TAG, "Failed to parse custom EQ packet", e)
                }
            }

            MessageOpcode.MICROPHONE_STREAM -> {
                try {
                    MicrophoneFrame.parsePacket(packet).forEach { frame ->
                        recordings.frame(frame)
                    }
                } catch (e: Exception) {
                    reports?.invalid()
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
    ): Boolean = sendListeningMode(mode, session, cycleFrom, stillRequested, queued = null)

    private fun sendListeningMode(
        mode: Int, session: Long, cycleFrom: Int?, stillRequested: () -> Boolean,
        queued: ListeningChanges.Request?
    ): Boolean = withWriter(false) { owner ->
        fun valid(): Boolean {
            if (sessionId != session || device.connectionState.value != ConnectionState.CONNECTED) return false
            val target = listeningTarget(device.macAddress, session, device.metadata.value, device.state.value)
            return mode in target.modes && (cycleFrom == null || target.current == cycleFrom) && stillRequested()
        }
        if (!valid()) return false
        val choice = queued ?: modeChanges.request(session, mode) ?: return false
        if (!modeChanges.canSend(choice)) return false
        val identifier = ControlCommandIdentifier.LISTENING_MODE
        this.session.supersede(identifier)
        val sent = writeControl(identifier, byteArrayOf(mode.toByte()), owner) {
            valid() && modeChanges.canSend(choice)
        }
        if (!sent) modeChanges.unconfirmed(choice)
        sent
    }

    private fun enqueue(expected: Long, slider: Any? = null, send: (BluetoothSocket) -> Unit) {
        val queue = uiWrites ?: return
        val accepted = queue.offer(expected, slider) {
            withWriter(Unit) { owner ->
                if (sessionId == expected && device.connectionState.value == ConnectionState.CONNECTED) send(owner)
            }
        }
        if (!accepted) Log.w(TAG, "Dropped an expired or excess UI command")
    }

    private val ControlCommandIdentifier.isLevel: Boolean
        get() = this == ControlCommandIdentifier.AUTO_ANC_STRENGTH || this == ControlCommandIdentifier.CHIME_VOLUME

    /** New slider positions and listening choices supersede older values from the same control. */
    fun queueControl(
        id: ControlCommandIdentifier,
        value: ByteArray,
        expected: Long = sessionId,
        permitted: () -> Boolean = { true },
    ) {
        if (id == ControlCommandIdentifier.LISTENING_MODE) {
            val queue = uiWrites ?: return
            val mode = value.singleOrNull()?.toInt() ?: return
            val choice = modeChanges.request(expected, mode) ?: return
            // Start the deadline at the tap, before the writer can block.
            val accepted = queue.offer(expected, id) {
                if (!sendListeningMode(mode, expected, null, permitted, choice))
                    modeChanges.unconfirmed(choice)
            }
            if (!accepted) modeChanges.unconfirmed(choice)
            return
        }
        val bytes = value.copyOf()
        if (id.isLevel && bytes.firstOrNull()?.toInt() !in 0..100) return
        val started = if (id.isLevel) android.os.SystemClock.elapsedRealtime() else null
        enqueue(expected, id.takeIf { it.isLevel }) { owner ->
            fun valid(): Boolean {
                if (!permitted()) return false
                if (started != null && (uiWrites?.canFinish(id) != true ||
                    android.os.SystemClock.elapsedRealtime() - started !in 0L until LEVEL_CONFIRMATION_MS)) return false
                if (id != ControlCommandIdentifier.AUTO_ANC_STRENGTH) return true
                val target = listeningTarget(device.macAddress, expected, device.metadata.value, device.state.value)
                return bytes.size == 1 && 4 in target.modes
            }
            if (!valid()) return@enqueue
            session.supersede(id)
            writeControl(id, bytes, owner, ::valid)
        }
    }

    internal fun toggleListeningMode(bit: Int, expected: Long) {
        enqueue(expected) { owner ->
            val id = ControlCommandIdentifier.LISTENING_MODE_CONFIGS
            val state = device.state.value
            val metadata = device.metadata.value
            if (metadata.model == AirPodsModel.UNKNOWN) return@enqueue
            val target = listeningTarget(device.macAddress, expected, metadata, state)
            val mask = SharedListeningModes.read(state.controlStates[id], target.modes) ?: return@enqueue
            if (mask.needsRepair) return@enqueue
            val changed = toggledListeningMask(mask.reported, bit, target.modes) ?: return@enqueue
            session.supersede(id)
            writeControl(id, byteArrayOf(changed.toByte()), owner)
        }
    }

    suspend fun repairSharedModes(
        expected: Long, baseline: SharedListeningModes, choice: Int
    ): Boolean = withContext(Dispatchers.IO) {
        withWriter(false) { owner ->
            val metadata = device.metadata.value
            if (sessionId != expected || device.connectionState.value != ConnectionState.CONNECTED ||
                metadata.model == AirPodsModel.UNKNOWN) return@withWriter false
            val id = ControlCommandIdentifier.LISTENING_MODE_CONFIGS
            val state = device.state.value
            val target = listeningTarget(device.macAddress, expected, metadata, state)
            val actual = SharedListeningModes.read(state.controlStates[id], target.modes)
            val replacement = actual?.replacement(baseline, choice) ?: return@withWriter false
            session.supersede(id)
            // Keep the observed value intact. Only an incoming report can confirm a repair.
            sendPacket(ControlCommandPacket.create(ControlCommand(id, byteArrayOf(replacement.toByte()))), owner)
        }
    }

    fun setHearingEnabled(enabled: Boolean, expected: Long, permitted: () -> Boolean): Boolean = withWriter(false) { owner ->
        if (expected != sessionId || device.connectionState.value != ConnectionState.CONNECTED || !permitted()) return false
        val value: Byte = if (enabled) 1 else 2
        val aid = ControlCommandIdentifier.HEARING_AID
        val assist = ControlCommandIdentifier.HEARING_ASSIST_CONFIG
        session.supersede(aid)
        session.supersede(assist)
        writeControl(aid, byteArrayOf(1, value), owner) && writeControl(assist, byteArrayOf(value), owner)
    }

    fun sendControlCommand(identifier: Byte, value: ByteArray): Boolean {
        val id = ControlCommandIdentifier.fromByte(identifier) ?: return false
        if (id == ControlCommandIdentifier.LISTENING_MODE)
            return selectListeningMode(value.singleOrNull()?.toInt() ?: return false, sessionId)
        return withWriter(false) { owner ->
            session.supersede(id)
            writeControl(id, value.copyOf(), owner)
        }
    }

    private fun writeControl(
        id: ControlCommandIdentifier, value: ByteArray, owner: BluetoothSocket,
        beforeWrite: (() -> Boolean)? = null
    ): Boolean {
        val packet = ControlCommandPacket.create(ControlCommand(id, value))
        if (!sendPacket(packet, owner, beforeWrite)) return false
        // Level editors own a short-lived draft. A flush cannot confirm it or
        // override a different physical selection that just arrived on the reader.
        if (id == ControlCommandIdentifier.LISTENING_MODE || id.isLevel) return true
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

    private fun sendNotificationRequest(owner: BluetoothSocket, beforeWrite: (() -> Boolean)? = null): Boolean {
        // note to self #1: third byte is 0xfd when ear detection is disabled
        // note to self #2: this can be sent any time, not just at the start of the aacp connection
        val payload = byteArrayOf(0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte())
        val packet = AACPPacket.createUnknownPacket(
            MessageOpcode.REQUEST_NOTIFICATIONS,
            payload
        )

        return sendPacket(packet, owner, beforeWrite)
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

    fun setHeartRateMonitoring(enabled: Boolean, expected: Long): Boolean = withWriter(false) {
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

    fun sendRename(name: String, expected: Long): Boolean = withWriter(false) { owner ->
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

    private inline fun sendToOtherHost(self: String, message: (String) -> AACPPacket): Boolean {
        if (!SmartRouting.validAddress(self)) return false
        val owner = socket ?: return false
        val target = device.state.value.connectedDevices.singleOrNull {
            !self.equals(it.macAddress.value, ignoreCase = true)
        } ?: return false
        return sendPacket(message(target.macAddress.value), owner)
    }

    fun sendMediaInformationNewDevice(selfMacAddress: String, targetMacAddress: String): Boolean {
        if (!SmartRouting.validAddress(selfMacAddress) || !SmartRouting.validAddress(targetMacAddress)) return false
        return sendPacket(SmartRouting.media(targetMacAddress, selfMacAddress, playing = false))
    }

    fun sendHijackRequest(selfMacAddress: String) =
        sendToOtherHost(selfMacAddress) { SmartRouting.takeover(it) }

    fun createHijackRequestPacket(targetMacAddress: String) = SmartRouting.takeover(targetMacAddress)

    fun sendMediaInformataion(selfMacAddress: String, streamingState: Boolean = false) =
        sendToOtherHost(selfMacAddress) { SmartRouting.media(it, selfMacAddress, streamingState) }

    fun sendSmartRoutingShowUI(selfMacAddress: String) =
        sendToOtherHost(selfMacAddress) { SmartRouting.takeover(it, showNearby = true) }

    fun sendHijackReversed(selfMacAddress: String) =
        sendToOtherHost(selfMacAddress, SmartRouting::reverse)

    fun createHijackReversedPacket(targetMacAddress: String) = SmartRouting.reverse(targetMacAddress)

    fun sendAddTiPiDevice(selfMacAddress: String, targetMacAddress: String): Boolean {
        if (!SmartRouting.validAddress(selfMacAddress) || !SmartRouting.validAddress(targetMacAddress)) return false
        return sendPacket(SmartRouting.join(targetMacAddress, selfMacAddress))
    }

    fun sendRawGesturesConfig(
        gestures: RawGestures,
        expected: Long,
        stillRequested: () -> Boolean
    ): Boolean = withWriter(false) { owner ->
        fun valid() = sessionId == expected && responding.value == expected &&
            device.connectionState.value == ConnectionState.CONNECTED && stillRequested()
        if (!valid()) return false
        val id = ControlCommandIdentifier.RAW_GESTURES_CONFIG
        val packet = ControlCommandPacket.create(ControlCommand(id, byteArrayOf(gestures.mask)))
        sendPacket(packet, owner, ::valid)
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

    private fun sendCountryCode(owner: BluetoothSocket): Boolean {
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

        return sendPacket(packet, owner)
    }

    internal fun adapterOff() = synchronized(lifecycleLock) {
        disconnect()
        // The device remains listed when Android turns the radio back on. Do not let
        // audio or control observations from the previous adapter session reappear.
        health.invalidateBluetooth()
    }

    /** Recheck the exact offer and live consumers under the same lock as incoming reports.
     * [allowed] only reads in-memory state. A blocked sender must not prevent retirement. */
    internal fun prepareRecovery(retry: ControlRecovery, allowed: () -> Boolean): Long? = synchronized(lifecycleLock) {
        if (stopped || socket == null || sessionId != retry.session ||
            device.connectionState.value != ConnectionState.CONNECTED) return null
        val state = device.state.value
        if (!state.owns || state.hasActiveCall() || ConversationLevel.speaking(state.conversationAwarenessState) ||
            recordings.busy || motion?.active == true || heartRateService != null || device.att.busy ||
            session.results.value.isApplying || listeningChange.value?.waiting == true) return null
        if (!allowed() || !updateCheck.canRecover(retry)) return null
        if (!disconnect(retry.session) || device.connectionState.value != ConnectionState.DISCONNECTING) return null
        device.updateConnectionState(ConnectionState.CONNECTING)
        sessionId
    }

    internal fun disconnect(expected: Long? = null, expectedLink: Long? = null): Boolean = synchronized(lifecycleLock) {
        if (expectedLink != null && expectedLink != linkId) return false
        if (expected != null && (expected != sessionId || device.connectionState.value != ConnectionState.CONNECTED)) {
            return false
        }
        val previous = socket
        transport = null
        responding.value = null
        _sessions.value = nextControlSession()
        linkId = sessionId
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
        startup.close()
        modeChanges.close()
        updateCheck.clear()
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
                audioSource = AudioSource.NONE,
                ownership = null,
                modelReport = null,
                microphoneReport = null,
                connectedDevices = emptyList(),
                componentState = emptySet(),
                conversationAwarenessState = 0,
                characteristics = emptyMap(),
                controlStates = emptyMap(),
                customEq = null,
                requestedEq = null,
                headTrackingState = BuddyState.INACTIVE,
                hrmState = BuddyState.INACTIVE,
                currentHeartRate = null
            )
        }
        true
    }

    internal fun updateCustomEq(expected: Long, slider: Boolean, transform: (CustomEq) -> CustomEq) {
        val started = android.os.SystemClock.elapsedRealtime()
        val initial = device.state.value
        val source = initial.editableEq
        val report = initial.customEq
        if (slider && source?.isEnabled() != true) return
        enqueue(expected, if (slider) CustomEq::class else null) { owner ->
            val state = device.state.value
            val current = state.editableEq
            // Each EQ frame contains all three bands. A stale slider would
            // overwrite newer settings, including bands the user never touched.
            val changed = state.customEq != report && current != source
            if (slider && (current?.isEnabled() != true || changed)) return@enqueue
            fun valid(): Boolean {
                if ((device.metadata.value.firmwareMajor ?: 0) < 9 ||
                    device.state.value.editableEq != current) return false
                return !slider || (uiWrites?.canFinish(CustomEq::class) == true &&
                    android.os.SystemClock.elapsedRealtime() - started in 0L until LEVEL_CONFIRMATION_MS)
            }
            if (!valid()) return@enqueue
            val next = transform(current ?: CustomEq(1, 50, 50, 50))
            if (next == current || !sendPacket(CustomEqPacket.create(next), owner, ::valid)) return@enqueue

            synchronized(lifecycleLock) {
                if (socket !== owner) return@enqueue
                device.updateState {
                    // A report can arrive before flush returns.
                    if (it.editableEq == current) it.copy(requestedEq = next) else it
                }
            }
        }
    }

    private val recordings = RecordingStream { recording ->
        device.updateState { it.copy(recordingState = recording) }
    }
    val recordingInputs get() = recordings.inputs

    fun startRecording(output: Recording, expected: Long): Boolean = withWriter(false) { owner ->
        val input = synchronized(lifecycleLock) {
            if (socket !== owner || sessionId != expected) return false
            recordings.reserve(output, expected) ?: return false
        }
        val started = requestMicrophoneStream(owner)
        val accepted = synchronized(lifecycleLock) {
            recordings.accept(input, started && socket === owner && sessionId == expected)
        }
        if (!accepted && started) endMicrophoneStream(owner)
        accepted
    }

    fun recordingProgress(input: RecordingInput, state: MicrophoneState) = recordings.progress(input, state)

    fun stopRecording(id: String, expected: Long): Unit = withWriter(Unit) { owner ->
        if (expected != sessionId) return
        val input = recordings.stop(id, expected) ?: return
        if (!endMicrophoneStream(owner)) input.error = RecordingError.STOP
        if (socket === owner && sessionId == expected) device.reconnectA2dp()
    }

    fun recordingFinished(input: RecordingInput, error: RecordingError?) = withWriter(Unit) {
        if (input.session != sessionId) return@withWriter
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
                val payload = data.command.payload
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
                    val received = android.os.SystemClock.elapsedRealtime()
                    device.updateState { it.withHeartRateReport(payload, timestamp, received) }
                }
                else -> Unit
            }
        }
    }
}
