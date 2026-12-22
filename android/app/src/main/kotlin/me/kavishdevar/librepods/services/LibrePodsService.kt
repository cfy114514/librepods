package me.kavishdevar.librepods.services

import android.Manifest
import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.appwidget.AppWidgetManager
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.media.AudioManager
import android.os.BatteryManager
import android.os.Build
import android.os.IBinder
import android.os.ParcelUuid
import android.os.SystemClock
import android.os.ext.SdkExtensions
import android.provider.Settings
import android.telecom.TelecomManager
import android.telecom.VideoProfile
import android.telephony.TelephonyCallback
import android.telephony.TelephonyManager
import android.util.Log
import android.view.View
import android.widget.RemoteViews
import android.widget.Toast
import androidx.core.app.NotificationCompat
import androidx.health.connect.client.permission.HealthPermission
import androidx.health.connect.client.records.HeartRateRecord
import java.time.ZoneOffset
import kotlin.collections.getOrNull
import kotlin.time.Duration
import kotlin.time.toJavaInstant
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import me.kavishdevar.librepods.LibrePodsApplication
import me.kavishdevar.librepods.R
import me.kavishdevar.librepods.audio.EldDecoder
import me.kavishdevar.librepods.audio.WavWriter
import me.kavishdevar.librepods.core.bluetooth.MacAddress
import me.kavishdevar.librepods.core.bluetooth.aacp.types.ControlCommandIdentifier
import me.kavishdevar.librepods.core.bluetooth.aacp.types.MagicKeyType
import me.kavishdevar.librepods.core.bluetooth.ble.BLEManager
import me.kavishdevar.librepods.core.data.apple.AccessoryState
import me.kavishdevar.librepods.core.data.heartrate.HeartRateSample
import me.kavishdevar.librepods.core.data.recording.Recording
import me.kavishdevar.librepods.core.devices.AirPodsSpecs
import me.kavishdevar.librepods.core.devices.AppleDevice
import me.kavishdevar.librepods.core.devices.AppleSettings
import me.kavishdevar.librepods.core.devices.AppleState
import me.kavishdevar.librepods.core.devices.BaseCapability
import me.kavishdevar.librepods.core.devices.BatteryComponent
import me.kavishdevar.librepods.core.devices.BatteryStatus
import me.kavishdevar.librepods.core.devices.CallGestures
import me.kavishdevar.librepods.core.devices.ComponentStatus
import me.kavishdevar.librepods.core.devices.ConnectionState
import me.kavishdevar.librepods.core.devices.Device
import me.kavishdevar.librepods.core.devices.DeviceComponent
import me.kavishdevar.librepods.core.devices.DeviceComponentState
import me.kavishdevar.librepods.core.devices.LidHistory
import me.kavishdevar.librepods.core.devices.format
import me.kavishdevar.librepods.core.devices.hasSameState
import me.kavishdevar.librepods.core.devices.isUsable
import me.kavishdevar.librepods.core.devices.listeningLevel
import me.kavishdevar.librepods.core.utils.redactMac
import me.kavishdevar.librepods.data.ListeningTarget
import me.kavishdevar.librepods.data.WidgetDevice
import me.kavishdevar.librepods.data.app.LibrePodsIntents
import me.kavishdevar.librepods.data.listeningTarget
import me.kavishdevar.librepods.data.tileTarget
import me.kavishdevar.librepods.data.widgetTarget
import me.kavishdevar.librepods.database.app.AppSettingsEntity
import me.kavishdevar.librepods.presentation.activities.MainActivity
import me.kavishdevar.librepods.presentation.overlays.IslandType
import me.kavishdevar.librepods.presentation.overlays.IslandWindow
import me.kavishdevar.librepods.presentation.overlays.ProximityCardWindow
import me.kavishdevar.librepods.presentation.widgets.BatteryWidget
import me.kavishdevar.librepods.presentation.widgets.NoiseControlWidget
import me.kavishdevar.librepods.presentation.widgets.listeningIcon
import me.kavishdevar.librepods.presentation.widgets.listeningLabel
import me.kavishdevar.librepods.utils.MediaController
import me.kavishdevar.librepods.utils.calculateLevel

private const val TAG = "LibrePodsService"

@SuppressLint("MissingPermission")
class LibrePodsService: Service() {
    private var started = false

    // Window ownership is confined to the main thread. Other devices cannot dismiss or repaint it.
    private var cardOwner: AppleDevice? = null
    private var islandOwner: AppleDevice? = null
    private val shownConnections = mutableSetOf<MacAddress>()
    private val pendingResume = mutableMapOf<MacAddress, Pair<Long, Long>>()

    private fun closeCard(device: AppleDevice) {
        if (cardOwner !== device) return
        cardOwner = null
        proximityCardWindow.close()
    }

    private fun closeIsland(device: AppleDevice) {
        if (islandOwner !== device) return
        islandOwner = null
        islandWindow.close()
    }

    private fun observeProximity(device: AppleDevice) {
        serviceCoroutineScope.launch {
            val checkpoint = getSharedPreferences("ble_popup_runtime_v2", MODE_PRIVATE)
            val boot = runCatching { Settings.Global.getInt(contentResolver, Settings.Global.BOOT_COUNT) }.getOrNull()
            val key = device.macAddress.value
            val saved = checkpoint.all[key] as? String
            val history = LidHistory(if (boot != null && saved?.startsWith("$boot:") == true)
                saved.substringAfter(':').toIntOrNull() else null)
            combine(
                device.state.map { it.lidReport }.distinctUntilChanged(),
                device.settings.map { it.showBottomSheetPopup }.distinctUntilChanged(),
                appDataRepository.settings.map { it.proximityCardSettings.requireBothBudsInCase }.distinctUntilChanged()
            ) { report, enabled, both -> Triple(report, enabled, both) }
                .collect { (report, enabled, both) ->
                    val before = history.counter
                    val opening = history.observe(report, both)
                    if (before != history.counter && boot != null) {
                        checkpoint.edit().putString(key, history.counter?.let { "$boot:$it" }).apply()
                    }
                    withContext(Dispatchers.Main.immediate) {
                        if (devices.value[device.macAddress] !== device || report != device.state.value.lidReport) return@withContext
                        if (!enabled || report?.eligible(both) != true || !device.settings.value.showBottomSheetPopup) {
                            closeCard(device)
                        } else if (opening && (proximityCardWindow.usingAccessibilityService ||
                                Settings.canDrawOverlays(this@LibrePodsService))) {
                            proximityCardWindow.show(
                                name = device.metadata.value.name,
                                batteries = device.state.value.battery,
                                spec = AirPodsSpecs.getSpec(device.metadata.value.model),
                                onConnect = { if (cardOwner === device) requestConnection(device) },
                                airPodsConnected = device.connectionState.value == ConnectionState.CONNECTED
                            )
                            cardOwner = device.takeIf { proximityCardWindow.isVisible }
                        }
                    }
                }
        }
    }

    private val _devices = MutableStateFlow<Map<MacAddress, Device<*, *, *>>>(emptyMap())
    val devices = _devices.asStateFlow()

    private val _listeningTargets = MutableStateFlow<Map<MacAddress, ListeningTarget>>(emptyMap())
    internal val listeningTargets = _listeningTargets.asStateFlow()

    internal fun cycleListeningMode(target: ListeningTarget) {
        val mode = target.next() ?: return
        serviceCoroutineScope.launch {
            if (listeningTargets.value.values.tileTarget() != target) return@launch
            val device = devices.value[target.address] as? AppleDevice ?: return@launch
            device.aacp.selectListeningMode(mode, target.sessionId, target.current)
        }
    }

    private fun observeListeningTarget(device: AppleDevice) {
        serviceCoroutineScope.launch {
            combine(device.state, device.metadata, device.connectionState) { state, metadata, connection ->
                if (connection == ConnectionState.CONNECTED) {
                    listeningTarget(device.macAddress, device.aacp.sessionId, metadata, state)
                } else null
            }.distinctUntilChanged().collect { target ->
                if (devices.value[device.macAddress] !== device) return@collect
                _listeningTargets.update {
                    if (target == null) it - device.macAddress else it + (device.macAddress to target)
                }
                updateWidgets()
                if (target != null) updateDeviceNotification(device)
            }
        }
    }

    private val serviceCoroutineScope = CoroutineScope(Dispatchers.IO + SupervisorJob())

    val irkMap = java.util.concurrent.ConcurrentHashMap<MacAddress, ByteArray>()
    val encKeyMap = java.util.concurrent.ConcurrentHashMap<MacAddress, ByteArray>()

    private val eldDecoder = EldDecoder()

    private val wavWriters = mutableMapOf<Recording, WavWriter>()

    private val appleRepository by lazy {
        (application as LibrePodsApplication).appleRepository
    }

    private val appDataRepository by lazy {
        (application as LibrePodsApplication).appDataRepository
    }

    private val widgetConfigRepository by lazy {
        (application as LibrePodsApplication).widgetConfigRepository
    }

    private val heartRateRepository by lazy {
        (application as LibrePodsApplication).heartRateRepository
    }


    private val bleManager by lazy {
        BLEManager(
            context = this,
            scope = serviceCoroutineScope,

            scanMode = appDataRepository.settings.value.bleScanMode,
            reportDelay = appDataRepository.settings.value.bleReportDelay,

            getDevices = { devices.value },

            irkMap = irkMap,
            encKeyMap = encKeyMap
        )
    }

    @Suppress("unused")
    private val recordingRepository by lazy {
        (application as LibrePodsApplication).recordingRepository
    }

    private val healthConnectClient by lazy {
        (application as LibrePodsApplication).healthConnectClient
    }

    private val islandWindow: IslandWindow by lazy {
        (application as LibrePodsApplication).islandWindow
    }

    private val proximityCardWindow: ProximityCardWindow by lazy {
        (application as LibrePodsApplication).proximityCardWindow
    }

    @Suppress("unused")
    private fun observeCameraState() {
        CoroutineScope(Dispatchers.IO).launch {
            LibrePodsAccessibilityService.isCameraOpen.collect { isCamera ->
                if (isCamera) {
                    Log.d(TAG, "Camera is open")
                } else {
                    Log.d(TAG, "Camera is closed")
                }
            }
        }
    }

    private var observingCalls = false
    private val calls = CallGestures<AppleDevice>(
        start = { request ->
            request.owner.beginCallGesture { answer -> handleCallGesture(request, answer) }
        },
        stop = AppleDevice::endCallGesture
    )

    private fun canControlCalls() =
        checkSelfPermission(Manifest.permission.READ_PHONE_STATE) == PackageManager.PERMISSION_GRANTED &&
            checkSelfPermission(Manifest.permission.ANSWER_PHONE_CALLS) == PackageManager.PERMISSION_GRANTED

    private val telephonyCallback = object : TelephonyCallback(), TelephonyCallback.CallStateListener {
        override fun onCallStateChanged(state: Int) {
            if (!observingCalls) return
            val ringing = state == TelephonyManager.CALL_STATE_RINGING
            if (ringing && !calls.ringing) attemptConnect("phone")
            calls.setRinging(ringing)
            refreshCallGestures()
        }
    }

    private fun AppleDevice.gestureSession(): Long? = aacp.sessionId.takeIf {
        settings.value.headGesturesEnabled && connectionState.value == ConnectionState.CONNECTED &&
            state.value.componentState.any { it.status == ComponentStatus.IN_EAR } &&
            BaseCapability.HEAD_GESTURES in AirPodsSpecs.getSpec(metadata.value.model).baseCapabilities
    }

    private fun observeGestureEligibility(device: AppleDevice) {
        serviceCoroutineScope.launch {
            combine(device.state, device.settings, device.metadata, device.connectionState) { _, _, _, _ ->
                device.gestureSession()
            }.distinctUntilChanged().collect {
                withContext(Dispatchers.Main.immediate) { refreshCallGestures() }
            }
        }
    }

    private fun refreshCallGestures() {
        if (!calls.ringing) return
        calls.reconcile(devices.value.values.filterIsInstance<AppleDevice>().mapNotNull { device ->
            device.gestureSession()?.let { device to it }
        })
    }

    @Suppress("DEPRECATION")
    private fun handleCallGesture(request: CallGestures.Request<AppleDevice>, answer: Boolean) {
        refreshCallGestures()
        if (!calls.consume(request) || !canControlCalls()) return
        try {
            // A queued gesture can arrive just after the user answers on the phone.
            if (getSystemService(TelephonyManager::class.java)?.callState != TelephonyManager.CALL_STATE_RINGING) return
            val telecom = getSystemService(TelecomManager::class.java) ?: return
            if (answer) telecom.acceptRingingCall(VideoProfile.STATE_AUDIO_ONLY)
            else if (!telecom.endCall()) return
            Toast.makeText(this, if (answer) R.string.call_accepted else R.string.call_rejected, Toast.LENGTH_SHORT).show()
        } catch (e: RuntimeException) {
            Log.w(TAG, "Call control unavailable", e)
        }
    }

    fun observeCalls(enabled: Boolean = canControlCalls()) {
        if (enabled == observingCalls) return
        val manager = getSystemService(TelephonyManager::class.java) ?: return
        try {
            if (enabled && canControlCalls()) {
                observingCalls = true
                manager.registerTelephonyCallback(mainExecutor, telephonyCallback)
            } else {
                observingCalls = false
                calls.setRinging(false)
                manager.unregisterTelephonyCallback(telephonyCallback)
            }
        } catch (e: RuntimeException) {
            observingCalls = false
            calls.setRinging(false)
            Log.w(TAG, "Telephony callback unavailable", e)
        }
    }

    private fun attemptConnect(trigger: String) {
        val candidates = bleManager.getCandidateDevicesForProxConnect()
        if (candidates.isEmpty()) {
            Log.d(TAG, "No valid BLE candidates found for $trigger takeover")
            return
        }

        for ((device, accessoryState) in candidates) {
            val settings = device.settings.value

            val shouldConnect = when (trigger) {
                "phone" -> when (accessoryState) {
                    AccessoryState.Disconnected -> settings.connectOnPhoneWhenAccessoryDisconnected
                    AccessoryState.Idle -> settings.connectOnPhoneWhenAccessoryIdle
                    AccessoryState.Music -> settings.connectOnPhoneWhenAccessoryMusic
                    else -> false
                }
                "media" -> when (accessoryState) {
                    AccessoryState.Disconnected -> settings.connectOnMediaWhenAccessoryDisconnected
                    AccessoryState.Idle -> settings.connectOnMediaWhenAccessoryIdle
                    AccessoryState.Music -> settings.connectOnMediaWhenAccessoryMusic
                    else -> false
                } else -> false
            }

            if (shouldConnect) {
                Log.i(
                    TAG,
                    "Connecting to ${device.macAddress.toRedactedString()} (state state: $accessoryState) for $trigger"
                )
                requestConnection(device)
                break
            }
        }
    }

    override fun onCreate() {
        super.onCreate()

        if (!hasBluetoothAccess() || !startForegroundNotification()) {
            stopSelf()
            return
        }
        serviceCoroutineScope.launch(Dispatchers.Main.immediate) {
            if (!appDataRepository.awaitInitialized() || !appDataRepository.state.value.hasCompletedOnboarding ||
                !hasBluetoothAccess()) {
                stopSelf()
                return@launch
            }
            startMonitoring()
        }
    }

    private fun startMonitoring() {
        started = true
        (application as LibrePodsApplication).activeService.value = this
        serviceCoroutineScope.launch {
            for (request in widgetRefresh) {
                try {
                    renderWidgets()
                } catch (e: Exception) {
                    if (!isActive) throw e
                    Log.w(TAG, "Could not refresh widgets", e)
                }
            }
        }
        updateWidgets()
        observeAppSettings()

        registerBluetoothReceivers()

        MediaController.initialize(
            audioManager = getSystemService(AudioManager::class.java),
            sharedPreferences = getSharedPreferences("settings", MODE_PRIVATE),
            localMac = null, // TODO: smart routing. MAC_ADDRESS message gives host mac?,
            musicPlayed = {
                attemptConnect("media")
            }
        )

        loadDevices()
        bleManager.start()
        observeCalls()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (started && intent != null) {
            when (intent.action) {
                LibrePodsIntents.ACTION_CONNECT -> {
                    val macAddress = intent.getStringExtra(LibrePodsIntents.Extras.MAC_ADDRESS)?.let { runCatching { MacAddress(it) }.getOrNull() }
                    val device = devices.value[macAddress]
                    device?.let(::requestConnection)
                }
                LibrePodsIntents.ACTION_SET_ANC_MODE -> {
                    val appWidgetId = intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, -1)
                    val macAddress = intent.getStringExtra(LibrePodsIntents.Extras.MAC_ADDRESS)?.let { runCatching { MacAddress(it) }.getOrNull() }

                    val ancMode = intent.getIntExtra(LibrePodsIntents.Extras.ANC_MODE, -1)
                    val session = intent.getLongExtra(LibrePodsIntents.Extras.SESSION, -1L)
                    if (ancMode in 1..4 && macAddress != null) serviceCoroutineScope.launch {
                        if (intent.hasExtra(AppWidgetManager.EXTRA_APPWIDGET_ID)) {
                            val config = widgetConfigRepository.configs().firstOrNull { it.appWidgetId == appWidgetId }
                            if (config?.macAddress != macAddress) {
                                updateWidgets()
                                return@launch
                            }
                        }
                        val device = devices.value[macAddress] as? AppleDevice ?: return@launch
                        if (!device.aacp.selectListeningMode(ancMode, session)) updateWidgets()
                    }
                }
            }
        }

        return super.onStartCommand(intent, flags, startId)
    }

    override fun onDestroy() {
        (application as LibrePodsApplication).activeService.compareAndSet(this, null)
        observeCalls(false)
        widgetRefresh.close()
        if (started) {
            unregisterBluetoothReceivers()
            bleManager.stop()
        }
        cardOwner?.let(::closeCard)
        islandOwner?.let(::closeIsland)
        pendingResume.clear()
        serviceCoroutineScope.cancel("Service stopped")
        devices.value.values.filterIsInstance<AppleDevice>().forEach { it.aacp.stopMonitoring() }
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun onDeviceConnected(bluetoothDevice: BluetoothDevice) {
        if (devices.value[MacAddress(bluetoothDevice.address)]?.connectionState?.value == ConnectionState.CONNECTED) {
            Log.d(TAG, "Device already connected: ${bluetoothDevice.address}")
            return
        }

        val device = devices.value[MacAddress(bluetoothDevice.address)] ?: createDevice(bluetoothDevice)

        if (device == null) {
            Log.d(TAG, "Unsupported device connected: ${bluetoothDevice.address}")
            return
        }

        requestConnection(device)
    }

    // Restore settings and cached state before the first socket can publish live values.
    private val initialization = java.util.concurrent.ConcurrentHashMap<MacAddress, Job>()

    private fun requestConnection(device: Device<*, *, *>) {
        val generation = (device as? AppleDevice)?.aacp?.sessionId
        serviceCoroutineScope.launch {
            initialization[device.macAddress]?.join()
            if (devices.value[device.macAddress] !== device || device !is AppleDevice ||
                device.aacp.sessionId != generation) return@launch
            if (device.connect() && device.settings.value.hrmAlertEnabled) device.startHr()
        }
    }

    private fun onDeviceDisconnected(mac: MacAddress) {
        Log.i(TAG, "Device disconnected: $mac")
        val device = devices.value[mac] ?: return
        shownConnections.remove(mac)
        pendingResume.remove(mac)
        if (device is AppleDevice) {
            closeCard(device)
            closeIsland(device)
        }
        device.disconnect()
        updateDeviceNotification(device = device)
    }

    private fun loadDevices() {
        val bluetoothAdapter = getSystemService(BluetoothManager::class.java).adapter
        val bondedDevices = runCatching { bluetoothAdapter.bondedDevices }.getOrNull() ?: return

        bondedDevices.forEach { bluetoothDevice ->
            if (devices.value.containsKey(MacAddress(bluetoothDevice.address))) return@forEach
            val device = createDevice(bluetoothDevice)
            if (device != null) {
                val notificationManager = getSystemService(NotificationManager::class.java)
                val channel = NotificationChannel(
                    "device_${device.macAddress}",
                    "Device ${device.metadata.value.name}",
                    NotificationManager.IMPORTANCE_LOW
                )
                notificationManager.createNotificationChannel(channel)

            }
        }
    }

    private val bluetoothReceiver = object : BroadcastReceiver() {
        @SuppressLint("MissingPermission")
        override fun onReceive(context: Context?, intent: Intent) {
            if (intent.action == BluetoothAdapter.ACTION_STATE_CHANGED) {
                when (intent.getIntExtra(BluetoothAdapter.EXTRA_STATE, -1)) {
                    BluetoothAdapter.STATE_ON -> {
                        loadDevices()
                        bleManager.start()
                    }
                    BluetoothAdapter.STATE_TURNING_OFF, BluetoothAdapter.STATE_OFF -> {
                        bleManager.stop()
                        cardOwner?.let(::closeCard)
                        islandOwner?.let(::closeIsland)
                        pendingResume.clear()
                        shownConnections.clear()
                        devices.value.values.filterIsInstance<AppleDevice>().forEach { it.adapterOff() }
                        updateWidgets()
                    }
                }
                return
            }
            val bluetoothDevice = intent.getParcelableExtra(
                "android.bluetooth.device.extra.DEVICE",
                BluetoothDevice::class.java
            )
            val action = intent.action

            if (bluetoothDevice != null) {
                when (action) {
                    android.bluetooth.BluetoothA2dp.ACTION_CONNECTION_STATE_CHANGED,
                    android.bluetooth.BluetoothHeadset.ACTION_CONNECTION_STATE_CHANGED -> {
                        val device = devices.value[MacAddress(bluetoothDevice.address)] as? AppleDevice ?: return
                        val profile = if (action == android.bluetooth.BluetoothA2dp.ACTION_CONNECTION_STATE_CHANGED)
                            me.kavishdevar.librepods.data.HealthAudioProfile.MEDIA
                        else me.kavishdevar.librepods.data.HealthAudioProfile.CALLS
                        val status = intent.getIntExtra(BluetoothProfile.EXTRA_STATE, -1)
                        device.aacp.profileChanged(profile, status)
                        if (action == android.bluetooth.BluetoothA2dp.ACTION_CONNECTION_STATE_CHANGED &&
                            status == BluetoothProfile.STATE_CONNECTED) {
                            val pending = pendingResume.remove(device.macAddress) ?: return
                            if (pending.first == device.aacp.sessionId &&
                                SystemClock.elapsedRealtime() - pending.second in 0L..8_000L &&
                                device.connectionState.value == ConnectionState.CONNECTED &&
                                earPresenceOf(device.state.value.componentState) != EarPresence.NONE) {
                                MediaController.sendPlay()
                            }
                        }
                    }
                    BluetoothDevice.ACTION_ACL_CONNECTED -> {
                        if (bluetoothDevice.uuids == null) {
                            bluetoothDevice.fetchUuidsWithSdp()
                        } else {
                            onDeviceConnected(bluetoothDevice)
                        }
                    }

                    BluetoothDevice.ACTION_ACL_DISCONNECTED -> onDeviceDisconnected(
                        MacAddress(
                            bluetoothDevice.address
                        )
                    )

                    BluetoothDevice.ACTION_UUID -> onDeviceConnected(bluetoothDevice)
                }
            }
        }
    }

    fun registerBluetoothReceivers() {
        val intentFilter = IntentFilter().apply {
            addAction(BluetoothAdapter.ACTION_STATE_CHANGED)
            addAction(android.bluetooth.BluetoothA2dp.ACTION_CONNECTION_STATE_CHANGED)
            addAction(android.bluetooth.BluetoothHeadset.ACTION_CONNECTION_STATE_CHANGED)
            addAction("android.bluetooth.device.action.ACL_CONNECTED")
            addAction("android.bluetooth.device.action.ACL_DISCONNECTED")
            addAction("android.bluetooth.device.action.UUID")
        }

        registerReceiver(bluetoothReceiver, intentFilter, RECEIVER_EXPORTED)
    }

    fun unregisterBluetoothReceivers() {
        unregisterReceiver(bluetoothReceiver)
    }

    private fun createDevice(
        bluetoothDevice: BluetoothDevice
    ): Device<*, *, *>? {

        val aacpUuid = ParcelUuid.fromString("74ec2172-0bad-4d01-8f77-997b2be0722a")

        val bluetoothManager = getSystemService(BluetoothManager::class.java)
        val bluetoothAdapter = bluetoothManager.adapter

        val isConnectedMethod = BluetoothDevice::class.java.getMethod("isConnected")
        isConnectedMethod.isAccessible = true

        val device = when {
            bluetoothDevice.uuids?.contains(aacpUuid) == true -> {
                Log.i(TAG, "Apple device detected: ${bluetoothDevice.address.redactMac()}")
                AppleDevice(
                    context = this,
                    bluetoothAdapter = bluetoothAdapter,
                    bluetoothDevice = bluetoothDevice,
                    currentState = if (isConnectedMethod.invoke(bluetoothDevice) as Boolean) ConnectionState.AVAILABLE else ConnectionState.DISCONNECTED
                )
            }

            else -> null
        }

        if (device is AppleDevice) {
            val restore = serviceCoroutineScope.launch(start = kotlinx.coroutines.CoroutineStart.LAZY) {
                val entity = appleRepository.load(device.macAddress)
                if (entity == null) {
                    val previous = getSharedPreferences("settings", MODE_PRIVATE).all
                    me.kavishdevar.librepods.core.devices.legacySettings(device.macAddress.value, previous)?.let { imported ->
                        device.updateSettings { imported }
                        appleRepository.saveSettings(device.macAddress, imported)
                    }
                } else {
                    val cache = entity.cache

                    // load irk at the earliest so we can start parsing
                    val irk = entity.cache.magicKeys[MagicKeyType.IRK]
                    if (irk != null) {
                        irkMap[device.macAddress] = irk
                        bleManager.updateIrkMap(irkMap)
                        Log.d(TAG, "Loaded IRK for device ${device.macAddress.toRedactedString()}")
                    }

                    val encKey = entity.cache.magicKeys[MagicKeyType.ENC_KEY]
                    if (encKey != null) {
                        encKeyMap[device.macAddress] = encKey
                        bleManager.updateEncKeyMap(encKeyMap)
                        Log.d(TAG, "Loaded ENC_KEY for device ${device.macAddress.toRedactedString()}")
                    }

                    val settings = entity.settings
                    val metadata = entity.metadata

                    device.loadInitialState(
                        state = AppleState().copy(
                            capabilities = cache.capabilities,
                            magicKeys = cache.magicKeys,
                            controlStates = cache.controlStates,
                        ),
                        settings = settings,
                        metadata = metadata
                    )
                }

                observeProximity(device)
                observeListeningTarget(device)
                observeGestureEligibility(device)
                observeStemActions(device)
                observeAppleState(device)
                observeAppleSettings(device)
                observeAppleMetadata(device)
                observeAppleMicrophoneFrames(device)
                observeConnectionState(device)
            }
            initialization[device.macAddress] = restore
            _devices.update { it + (device.macAddress to device) }
            restore.start()
            if (device.connectionState.value == ConnectionState.AVAILABLE) requestConnection(device)
        }

        return device
    }

    private fun observeStemActions(device: AppleDevice) {
        serviceCoroutineScope.launch {
            me.kavishdevar.librepods.shortcuts.observeStems(
                device, { devices.value[device.macAddress] === device && serviceCoroutineScope.isActive }
            )
        }
    }

    fun observeConnectionState(device: Device<*, *, *>) {
        serviceCoroutineScope.launch {
            var previousConnectionState = ConnectionState.DISCONNECTED
            device.connectionState.collect { state ->
                withContext(Dispatchers.Main.immediate) {
                    if (cardOwner === device) proximityCardWindow.updateConnectionState(state == ConnectionState.CONNECTED)
                    if (device is AppleDevice && state == ConnectionState.CONNECTED) {
                        showIsland(device)
                    } else pendingResume.remove(device.macAddress)
                }
                updateWidgets()

                if (previousConnectionState != state) updateDeviceNotification(device)

                if (previousConnectionState == ConnectionState.DISCONNECTED && state == ConnectionState.AVAILABLE) {
                    when (device) {
                        is AppleDevice -> {
                            val settings = device.settings.value
                            val state = device.state.value
                            if (
                                settings.alwaysConnectWhenAccessoryDisconnected &&
                                state.state == AccessoryState.Disconnected &&
                                System.currentTimeMillis() - state.lastDisconnected > 5_000
                            ) {
                                Log.i(TAG, "device ${device.macAddress.toRedactedString()} is nearby and disconnected, connecting")
                                requestConnection(device)
                            }
                        }
                    }
                }

                previousConnectionState = state
            }
        }
    }

    fun observeAppSettings(): Job {
        var oldAppSettings: AppSettingsEntity = appDataRepository.settings.value

        return serviceCoroutineScope.launch {
            appDataRepository.settings.collect { settings ->
                if (oldAppSettings.bleReportDelay != settings.bleReportDelay) {
                    bleManager.updateReportDelay(settings.bleReportDelay)
                }
                if (oldAppSettings.bleScanMode != settings.bleScanMode) {
                    bleManager.updateScanMode(settings.bleScanMode)
                }

                islandWindow.updateSettings(settings)
                proximityCardWindow.updateSettings(settings)
                oldAppSettings = settings
            }
        }
    }

    fun observeAppleState(device: AppleDevice) {
        serviceCoroutineScope.launch { device.aacp.historyChanges.collect { updateWidgets() } }
        serviceCoroutineScope.launch {
            var previousState = device.state.value

            device.state.collect { state ->
                val deviceSettings = device.settings.value

                if (state.aacpPackets != previousState.aacpPackets) {
                    if (!appDataRepository.state.value.hasConnectedToAACP) {
                        appDataRepository.updateState { it.copy(hasConnectedToAACP = true) }
                    }
                    if (appDataRepository.state.value.firstSuccessfulConnectionTime == null) {
                        appDataRepository.updateState { it.copy(firstSuccessfulConnectionTime = System.currentTimeMillis()) }
                    }
                }

                if (state.state != previousState.state) {
                    if (state.state == AccessoryState.Disconnected &&
                        deviceSettings.alwaysConnectWhenAccessoryDisconnected &&
                        device.connectionState.value == ConnectionState.AVAILABLE &&
                        System.currentTimeMillis() - state.lastDisconnected > 5_000) {
                        requestConnection(device)
                    } else if (MediaController.getMusicActive()) {
                        attemptConnect("media")
                    }
                }

                val keysChanged = state.magicKeys != previousState.magicKeys
                if (keysChanged) {
                    state.magicKeys[MagicKeyType.IRK]?.let { irkMap[device.macAddress] = it }
                    state.magicKeys[MagicKeyType.ENC_KEY]?.let { encKeyMap[device.macAddress] = it }
                    bleManager.updateIrkMap(irkMap)
                    bleManager.updateEncKeyMap(encKeyMap)
                }
                if (keysChanged || (state.capabilities.isNotEmpty() && state.capabilities != previousState.capabilities) ||
                    (state.controlStates.isNotEmpty() && state.controlStates != previousState.controlStates)) {
                    appleRepository.saveCacheFromState(device.macAddress, state)
                }

                val batteryChanged = !state.battery.hasSameState(previousState.battery)
                if (batteryChanged) {
                    updateWidgets()
                    withContext(Dispatchers.Main.immediate) {
                        if (device.connectionState.value == ConnectionState.CONNECTED) showIsland(device)
                        if (islandOwner === device && islandWindow.isVisible) {
                            state.battery.listeningLevel()?.let(islandWindow::updateBattery)
                        }
                        if (cardOwner === device && proximityCardWindow.isVisible) {
                            proximityCardWindow.updateBatteries(state.battery)
                        }
                    }
                }
                if (state.componentState != previousState.componentState) {
                    Log.i(
                        TAG,
                        "component state changed for device ${device.macAddress.toRedactedString()}"
                    )
                    Log.d(TAG, "component state: ${state.componentState}")

                    val earDetectionCtrlCmdValue =
                        state.controlStates[ControlCommandIdentifier.EAR_DETECTION_CONFIG]
                            ?: byteArrayOf(0x01.toByte())
                    Log.d(
                        TAG,
                        "ear detection control command value: ${earDetectionCtrlCmdValue.toHexString()}"
                    )
                    val earDetectionEnabled = earDetectionCtrlCmdValue.firstOrNull() == 0x01.toByte() && deviceSettings.earDetectionEnabled
                    Log.d(TAG, "ear detection enabled: $earDetectionEnabled")
                    if (earDetectionEnabled && device.connectionState.value == ConnectionState.CONNECTED) {
                        withContext(Dispatchers.Main.immediate) { processComponentStateChange(
                            device = device,
                            previousComponentState = previousState.componentState,
                            newComponentState = state.componentState,
                            disconnectWhenNotWearing = deviceSettings.disconnectWhenNotWearing
                        ) }
                    }
                }

                if (state.controlStates != previousState.controlStates) {
                    withContext(Dispatchers.Main.immediate) {
                        if (islandOwner === device && islandWindow.isVisible) {
                            val controls = state.controlStates
                            val mode = controls[ControlCommandIdentifier.LISTENING_MODE]?.firstOrNull()?.toInt()
                            if (mode != null) islandWindow.updateNoiseControl(
                                mode,
                                controls[ControlCommandIdentifier.AUTO_ANC_STRENGTH]?.firstOrNull()?.toInt() ?: 50,
                                controls[ControlCommandIdentifier.ALLOW_OFF_OPTION]?.firstOrNull() == 1.toByte()
                            )
                        }
                    }
                }
                if (batteryChanged) {
                    updateDeviceNotification(device)
                }

                if (state.conversationAwarenessState != previousState.conversationAwarenessState) {
                    Log.i(
                        TAG,
                        "conversation awareness state changed for device ${device.macAddress.toRedactedString()}"
                    )
                    Log.d(
                        TAG,
                        "conversation awareness state: ${state.conversationAwarenessState}"
                    )

                    when (state.conversationAwarenessState) {
                        1 -> {
                            MediaController.startSpeaking()
                            MediaController.setVolume(
                                deviceSettings.conversationAwarenessVolume.toInt()
                            )
                        }

                        2 -> {
                            MediaController.setVolume(
                                deviceSettings.conversationAwarenessReducedVolume.toInt()
                            )
                        }

                        3 -> {
                            MediaController.setVolume(
                                deviceSettings.conversationAwarenessVolume.toInt()
                            )
                        }

                        6, 7, 8, 9 -> {
                            MediaController.stopSpeaking()
                        }
                    }
                }

                if (state.currentHeartRate?.timestamp != previousState.currentHeartRate?.timestamp) {
                    state.currentHeartRate?.let { heartRateSample ->
                        Log.i(
                            TAG,
                            "current heart rate changed from device ${device.macAddress.toRedactedString()}"
                        )
                        Log.d(
                            TAG,
                            "current heart rate: ${heartRateSample.bpm} bpm, timestamp: ${heartRateSample.timestamp.toJavaInstant()}. processing."
                        )

                        processHeartRateSample(
                            heartRateSample = heartRateSample,
                            interval = state.heartRateInterval,
                            alertThreshold = deviceSettings.hrmAlertThreshold
                        )
                    }
                }

                if (state.recordingState != previousState.recordingState) {
                    Log.i(
                        TAG,
                        "recording state changed for device ${device.macAddress.toRedactedString()}"
                    )
                    Log.d(TAG, "recording state: ${state.recordingState}")
                    if (previousState.recordingState.isRecording && !state.recordingState.isRecording) {
                        previousState.recordingState.recording?.let { recording ->
                            wavWriters[recording]?.close()
                        }
                    } else if (!previousState.recordingState.isRecording && state.recordingState.isRecording) {
                        state.recordingState.recording?.let { recording ->
                            try {
                                val wavWriter = WavWriter(recording.file)
                                wavWriters[recording] = wavWriter
                            } catch (e: Exception) {
                                Log.e(TAG, "Failed to create WavWriter for recording: ${recording.file}", e)
                            }
                        }
                    } else {
                        Log.w(TAG, "Recording state changed but no action taken. previous: ${previousState.recordingState}, current: ${state.recordingState}")
                    }
                }
                previousState = state
            }
        }
    }

    fun observeAppleSettings(device: AppleDevice) {
        serviceCoroutineScope.launch {
            var previousSettings = device.settings.value

            device.settings.collect { settings ->
                if (settings != previousSettings) {
                    Log.i(TAG, "settings changed for device ${device.macAddress.toRedactedString()}")

                    appleRepository.saveSettings(device.macAddress, settings)
                    if (!settings.showIslandPopup) withContext(Dispatchers.Main.immediate) { closeIsland(device) }
                    if (settings.showBatteryHistory != previousSettings.showBatteryHistory ||
                        settings.batteryHistoryDays != previousSettings.batteryHistoryDays) updateWidgets()
                }
                previousSettings = settings
            }
        }
    }

    fun observeAppleMetadata(device: AppleDevice) {
        serviceCoroutineScope.launch {
            var previousMetadata = device.metadata.value

            device.metadata.collect { metadata ->
                if (metadata != previousMetadata) {
                    Log.i(TAG, "metadata changed for device ${device.macAddress.toRedactedString()}")
                    Log.d(TAG, "metadata: $metadata")

                    appleRepository.saveMetadata(device.macAddress, metadata)

                    setAppleBluetoothMetadata(device)

                    val notificationManager = getSystemService(NotificationManager::class.java)
                    val channel =
                        notificationManager.getNotificationChannel("device_${device.macAddress}")
                    channel?.name = "Device ${metadata.name}"
                    notificationManager.createNotificationChannel(channel)
                }
                previousMetadata = metadata
            }
        }
    }

    fun observeAppleMicrophoneFrames(device: AppleDevice) {
        serviceCoroutineScope.launch {
            device.microphoneFrames.collect { frame ->
                val state = device.state.value

                if (state.recordingState.isRecording) {
                    eldDecoder.decode(
                        accessUnit = frame.accessUnit
                    ) { pcm ->
                        wavWriters[state.recordingState.recording]?.write(pcm)

                        device.updateMicrophoneState {
                            it.copy(
                                isActive = true,
                                packetsReceived = it.packetsReceived + 1,
                                durationMs = it.durationMs + 30,
                                level = calculateLevel(pcm)
                            )
                        }
                    }
                }
            }
        }
    }

    fun showIsland(
        device: Device<*, *, *>,
        type: IslandType = IslandType.CONNECTED,
        reversed: Boolean = false,
        otherDeviceName: String? = null
    ) {
        Log.d(TAG, "Showing island window")

        val state = device.state.value
        val settings = device.settings.value

        when (state) {
            is AppleState -> {
                val device = device as AppleDevice
                val state = device.state.value
                val settings = settings as AppleSettings
                val metadata = device.metadata.value

                if (type == IslandType.CONNECTED && (device.connectionState.value != ConnectionState.CONNECTED ||
                    device.macAddress in shownConnections)) return

                if (settings.showIslandPopup) {
                    if (!islandWindow.usingAccessibilityService && !Settings.canDrawOverlays(this)) {
                        Log.w(TAG, "No permission for SYSTEM_ALERT_WINDOW")
                        return
                    }

                    Log.i(TAG, "Showing island for device ${device.macAddress.toRedactedString()}")

                    val batteryPercentage = state.battery.listeningLevel() ?: return
                    val target = listeningTarget(device.macAddress, device.aacp.sessionId, metadata, state)
                    islandWindow.show(
                        name = metadata.name,
                        batteryLevel = batteryPercentage,
                        type = type,
                        reversed = reversed,
                        otherDeviceName = otherDeviceName,

                        openApp = {
                            val intent = Intent(
                                this,
                                MainActivity::class.java,
                            ).apply {
                                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            }
                            startActivity(intent)
                        },

                        supportsListening = target.modes.isNotEmpty(),
                        supportsAdaptive = 4 in target.modes,
                        showOffListeningMode = 1 in target.modes,
                        noiseControlModeValue = state.controlStates[ControlCommandIdentifier.LISTENING_MODE]?.getOrNull(0)?.toInt() ?: 3,
                        onNoiseControlModeChanged = { mode ->
                            serviceCoroutineScope.launch { device.aacp.selectListeningMode(mode, target.sessionId) }
                        },
                        adaptiveStrength = state.controlStates[ControlCommandIdentifier.AUTO_ANC_STRENGTH]?.getOrNull(0)?.toInt() ?: 50,
                        onAdaptiveStrengthChanged = {
                            device.setControlCommand(
                                ControlCommandIdentifier.AUTO_ANC_STRENGTH, it
                            )
                        }
                    )
                    if (islandWindow.isVisible) {
                        islandOwner = device
                        if (type == IslandType.CONNECTED) shownConnections.add(device.macAddress)
                    }
                }
            }

            else -> {
                Log.d(
                    TAG,
                    "Unsupported device state: ${device.state.value.javaClass.simpleName}, not showing island"
                )
                return
            }
        }
    }

    fun updateDeviceNotification(
        device: Device<*, *, *>
    ) {
        val notificationManager = getSystemService(NotificationManager::class.java)

        val notificationIntent = Intent(this, MainActivity::class.java)
        val pendingIntent = PendingIntent.getActivity(
            this,
            0,
            notificationIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notificationId = device.macAddress.toNotificationId()

        if (device.connectionState.value == ConnectionState.CONNECTED || device.connectionState.value == ConnectionState.AVAILABLE) {
            when (device) {
                is AppleDevice -> {
                    Log.d(
                        TAG,
                        "Updating notification for Apple device ${device.macAddress.toRedactedString()}"
                    )

                    val updatedNotificationBuilder =
                        NotificationCompat.Builder(this, "device_${device.macAddress}")
                            .setSmallIcon(R.drawable.ic_airpods)
                            .setContentTitle(device.metadata.value.name)
                            .setContentText(device.state.value.battery.filter { it.isUsable() }.joinToString(" ") { "${it.component.name[0]}: ${it.level}%" })
                            .setContentIntent(pendingIntent)
                            .setCategory(Notification.CATEGORY_STATUS)
                            .setPriority(NotificationCompat.PRIORITY_LOW)
                            .setOngoing(true)
                    val session = device.aacp.sessionId
                    fun addButton(icon: Int, label: Int, mode: Int? = null) {
                        val request = Intent(this, LibrePodsService::class.java).apply {
                            identifier = "notification/${device.macAddress.value}/$session/${mode ?: 0}"
                            putExtra(LibrePodsIntents.Extras.MAC_ADDRESS, device.macAddress.value)
                            if (mode == null) {
                                action = LibrePodsIntents.ACTION_CONNECT
                            } else {
                                action = LibrePodsIntents.ACTION_SET_ANC_MODE
                                putExtra(LibrePodsIntents.Extras.ANC_MODE, mode)
                                putExtra(LibrePodsIntents.Extras.SESSION, session)
                            }
                        }
                        updatedNotificationBuilder.addAction(icon, getString(label), PendingIntent.getService(
                            this, notificationId, request, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                        ))
                    }
                    if (device.connectionState.value == ConnectionState.CONNECTED) {
                        val target = listeningTarget(device.macAddress, session, device.metadata.value, device.state.value)
                        for (mode in target.modes) {
                            addButton(listeningIcon(mode), listeningLabel(mode), mode)
                        }
                    } else {
                        addButton(R.drawable.ic_power, R.string.connect)
                    }

                    val updatedNotification = updatedNotificationBuilder.build()

                    notificationManager.notify(notificationId, updatedNotification)
                }
            }

        } else {
            notificationManager.cancel(notificationId)
        }
    }

    private fun startForegroundNotification(): Boolean {
        val disconnectedNotificationChannel = NotificationChannel(
            "foreground_service_status",
            getString(R.string.foreground_service_status),
            NotificationManager.IMPORTANCE_LOW
        )

        val hrmAlertChannel = NotificationChannel(
            "hrm_alert",
            getString(R.string.heart_rate_alert),
            NotificationManager.IMPORTANCE_HIGH
        )

        val notificationManager = getSystemService(NotificationManager::class.java)
        notificationManager.createNotificationChannel(disconnectedNotificationChannel)
        notificationManager.createNotificationChannel(hrmAlertChannel)

        val notificationSettingsIntent = Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS).apply {
            putExtra(Settings.EXTRA_APP_PACKAGE, packageName)
            putExtra(Settings.EXTRA_CHANNEL_ID, "foreground_service_status")
        }

        val pendingIntentNotifDisable = PendingIntent.getActivity(
            this,
            0,
            notificationSettingsIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notification = NotificationCompat.Builder(this, "foreground_service_status")
            .setSmallIcon(R.drawable.ic_airpods).setContentTitle(getString(R.string.service_running))
            .setContentText(getString(R.string.foreground_notification_description))
            .setContentIntent(pendingIntentNotifDisable).setCategory(Notification.CATEGORY_SERVICE)
            .setPriority(NotificationCompat.PRIORITY_LOW).setOngoing(true).build()

        return try {
            startForeground(1, notification)
            true
        } catch (e: RuntimeException) {
            Log.w(TAG, "Foreground service not permitted", e)
            false
        }
    }

    private val widgetRefresh = Channel<Unit>(Channel.CONFLATED)

    fun updateWidgets() {
        widgetRefresh.trySend(Unit)
    }

    private suspend fun renderWidgets() {
        val manager = AppWidgetManager.getInstance(this)
        val ids = manager.getAppWidgetIds(ComponentName(this, BatteryWidget::class.java))
        val controlIds = manager.getAppWidgetIds(ComponentName(this, NoiseControlWidget::class.java))
        if (ids.isEmpty() && controlIds.isEmpty()) return
        val configs = widgetConfigRepository.configs().associateBy { it.appWidgetId }
        val targets = listeningTargets.value
        for (id in controlIds) {
            val target = configs[id]?.let { targets[it.macAddress] }
            manager.updateAppWidget(id, NoiseControlWidget.views(this, id, target))
        }
        if (ids.isEmpty()) return
        val candidates = devices.value.values.filterIsInstance<AppleDevice>().map {
            WidgetDevice(it.macAddress.value, it.connectionState.value == ConnectionState.CONNECTED, it.aacp.widgetReadings())
        }
        val widgetMobileBatteryEnabled = getSharedPreferences("settings", MODE_PRIVATE)
            .getBoolean("show_phone_battery_in_widget", false)
        for (id in ids) {
            val readings = candidates.widgetTarget(configs[id]?.macAddress?.value)?.readings
            val views = RemoteViews(packageName, R.layout.battery_widget)
            views.setOnClickPendingIntent(R.id.battery_widget, BatteryWidget.openApp(this))

            fun bind(index: Int, label: Int, text: Int, progress: Int, icon: Int) {
                val reading = readings?.getOrNull(index)
                val level = reading?.level
                val historical = reading?.historical == true
                val value = level?.let { "$it%" } ?: "—"
                val description = when {
                    level == null -> getString(R.string.widget_unknown)
                    historical && reading.observedAt != null -> getString(R.string.battery_history_reading, level,
                        java.text.DateFormat.getDateTimeInstance(java.text.DateFormat.SHORT, java.text.DateFormat.SHORT)
                            .format(java.util.Date(reading.observedAt!!)))
                    historical -> "$value ${getString(R.string.widget_historical)}"
                    else -> value
                }
                views.setContentDescription(text, "${getString(label)}, $description")
                views.setTextViewText(text, if (historical) "$value*" else value)
                views.setProgressBar(progress, 100, level ?: 0, false)
                views.setViewVisibility(icon, if (!historical && reading?.charging == true) View.VISIBLE else View.GONE)
            }
            bind(0, R.string.left, R.id.left_battery_widget, R.id.left_battery_progress, R.id.left_charging_icon)
            bind(1, R.string.right, R.id.right_battery_widget, R.id.right_battery_progress, R.id.right_charging_icon)
            bind(2, R.string.case_alt, R.id.case_battery_widget, R.id.case_battery_progress, R.id.case_charging_icon)
            views.setViewVisibility(
                R.id.phone_battery_widget_container,
                if (widgetMobileBatteryEnabled) View.VISIBLE else View.GONE
            )
            if (widgetMobileBatteryEnabled) {
                val batteryManager = getSystemService(BatteryManager::class.java)
                val batteryLevel =
                    batteryManager.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
                val charging =
                    batteryManager.getIntProperty(BatteryManager.BATTERY_PROPERTY_STATUS) == BatteryManager.BATTERY_STATUS_CHARGING
                views.setTextViewText(
                    R.id.phone_battery_widget, if (batteryLevel in 0..100) "$batteryLevel%" else "—"
                )
                views.setViewVisibility(
                    R.id.phone_charging_icon, if (charging) View.VISIBLE else View.GONE
                )
                views.setProgressBar(
                    R.id.phone_battery_progress, 100, batteryLevel.coerceIn(0, 100), false
                )
            }
            manager.updateAppWidget(id, views)
        }
    }

    private fun processComponentStateChange(
        device: Device<*, *, *>,
        previousComponentState: Set<DeviceComponentState>,
        newComponentState: Set<DeviceComponentState>,
        disconnectWhenNotWearing: Boolean
    ) {
        val old = earPresenceOf(previousComponentState)
        val new = earPresenceOf(newComponentState)
        if (old == new) return

        Log.d(TAG, "earPresence: $old -> $new")

        // new != NONE because old!=new
        if (old == EarPresence.NONE) {
            showIsland(
                device = device,
                type = IslandType.CONNECTED
            )
            Log.i(TAG, "User put in at least one component, showing island.")
        }

        if (new == EarPresence.NONE && appDataRepository.settings.value.islandSettings.keepCompactVisible) {
            if (device is AppleDevice) closeIsland(device)
        }

        var justEnabledA2dp = false

        when {
            old == EarPresence.NONE -> {
                Log.d(
                    TAG,
                    "User put in at least one component, enabling audio for device ${device.macAddress.toRedactedString()}"
                )
                if (device is AppleDevice && MediaController.iPausedTheMedia) {
                    pendingResume[device.macAddress] = device.aacp.sessionId to SystemClock.elapsedRealtime()
                }
                device.enableAudio()
                device.connectA2dp()
                justEnabledA2dp = true

                if (MediaController.getMusicActive()) {
                    MediaController.userPlayedTheMedia = true
                }
                if (new == EarPresence.PARTIAL) {
                    MediaController.sendPlay()
                    MediaController.iPausedTheMedia = false
                }
            }

            new == EarPresence.NONE -> {
                pendingResume.remove(device.macAddress)
                MediaController.sendPause(force = true)
                if (disconnectWhenNotWearing) {
                    Log.d(
                        TAG,
                        "Disconnecting audio for device ${device.macAddress.toRedactedString()} because user took out all components and disconnectWhenNotWearing is true"
                    )
                    device.disableAudio()
                    device.disconnectAudio()
                }
            }
        }

        when {
            new == EarPresence.FULL -> {
                Log.d("AirPodsParser", "User put in all components.")
                MediaController.userPlayedTheMedia = false
                if (!justEnabledA2dp) {
                    MediaController.sendPlay()
                    MediaController.iPausedTheMedia = false
                }
            }

            old == EarPresence.FULL -> {
                Log.d("AirPodsParser", "User took one out.")
                MediaController.userPlayedTheMedia = false
                if (new == EarPresence.PARTIAL) {
                    MediaController.sendPause()
                }
            }
        }
    }

    private fun processHeartRateSample(heartRateSample: HeartRateSample, interval: Duration, alertThreshold: Int) {
        CoroutineScope(Dispatchers.IO).launch {
            Log.d(TAG, "inserting to local db")
            heartRateRepository.insert(heartRateSample)
        }

        CoroutineScope(Dispatchers.Default).launch {
            val notificationManager = getSystemService(NotificationManager::class.java)

            if (heartRateSample.bpm > alertThreshold) {
                val notification = NotificationCompat.Builder(this@LibrePodsService, "hrm_alert")
                    .setSmallIcon(R.drawable.ic_pulse_alert)
                    .setContentTitle(getString(R.string.high_heart_rate))
                    .setContentText(
                        getString(
                            R.string.high_heart_rate_notification_text,
                            heartRateSample.bpm
                        )
                    )
                    .setPriority(NotificationCompat.PRIORITY_MAX)
                    .setOngoing(true)
                    .build()

                notificationManager.notify(999, notification)
            } else {
                if (notificationManager.activeNotifications.any { it.id == 999 }) {
                    notificationManager.cancel(999)
                }
            }
        }

        CoroutineScope(Dispatchers.IO).launch {
            if (SdkExtensions.getExtensionVersion(Build.VERSION_CODES.UPSIDE_DOWN_CAKE) >= 7) {
                if (checkSelfPermission(HealthPermission.getWritePermission(HeartRateRecord::class)) != PackageManager.PERMISSION_GRANTED) return@launch
                val healthConnectHeartRateSample = HeartRateRecord.Sample(
                    time = heartRateSample.timestamp.toJavaInstant(),
                    beatsPerMinute = heartRateSample.bpm.toLong()
                )

                val zoneOffset =
                    ZoneOffset.systemDefault().rules.getOffset(heartRateSample.timestamp.toJavaInstant())

                val heartRateRecord = HeartRateRecord(
                    startTime = (heartRateSample.timestamp - interval).toJavaInstant(),
                    endTime = heartRateSample.timestamp.toJavaInstant(),
                    startZoneOffset = zoneOffset,
                    endZoneOffset = zoneOffset,
                    samples = listOf(healthConnectHeartRateSample),
                    metadata = androidx.health.connect.client.records.metadata.Metadata.autoRecorded(
                        device = androidx.health.connect.client.records.metadata.Device(type = androidx.health.connect.client.records.metadata.Device.TYPE_HEARABLE)
                    )
                )

                if (healthConnectClient != null) {
                    CoroutineScope(Dispatchers.IO).launch {
                        try {
                            healthConnectClient!!.insertRecords(listOf(heartRateRecord))
                        } catch (e: Exception) {
                            Log.e(TAG, "Error inserting heart rate record", e)
                        }
                    }
                } else {
                    Log.w(TAG, "Health Connect client not available")
                }
            } else {
                Log.d(TAG, "U SDK Extension <7")
            }
        }
    }

    // TODO: Shizuku
    private fun setAppleBluetoothMetadata(
        @Suppress("unused") device: AppleDevice
    ) {
        /* val macAddress = device.macAddress.value
        val metadata = device.metadata.value
        val spec = AirPodsSpecs.getSpec(metadata.model)

        shizuku.setMetadata(
            macAddress,
            BluetoothMetadata.METADATA_MAIN_ICON,
            resToUri(spec.primaryImageRes).toString().toByteArray()
        )
        shizuku.setMetadata(
            macAddress, BluetoothMetadata.METADATA_MODEL_NAME, metadata.modelNumber.toByteArray()
        )
        shizuku.setMetadata(
            macAddress,
            BluetoothMetadata.METADATA_DEVICE_TYPE,
            BluetoothMetadata.DEVICE_TYPE_UNTETHERED_HEADSET.toByteArray()
        )
        spec.caseImageRes?.let {
            shizuku.setMetadata(
                macAddress,
                BluetoothMetadata.METADATA_UNTETHERED_CASE_ICON,
                resToUri(it).toString().toByteArray()
            )
        }
//        shizuku.setMetadata(
//            macAddress,
//            BluetoothMetadata.METADATA_UNTETHERED_RIGHT_ICON,
//            resToUri(spec.components.find { it.type == DeviceComponent.RIGHT }.imageRes).toString().toByteArray()
//        )
//        shizuku.setMetadata(
//            macAddress,
//            BluetoothMetadata.METADATA_UNTETHERED_LEFT_ICON,
//            resToUri(spec.components.find { it.type == DeviceComponent.LEFT }.imageRes).toString().toByteArray()
//        )
        shizuku.setMetadata(
            macAddress,
            BluetoothMetadata.METADATA_MANUFACTURER_NAME,
            metadata.manufacturer.toByteArray()
        )
        shizuku.setMetadata(
            macAddress, BluetoothMetadata.METADATA_COMPANION_APP, "me.kavishdevar.librepods".toByteArray()
        )
        shizuku.setMetadata(
            macAddress,
            BluetoothMetadata.METADATA_UNTETHERED_CASE_LOW_BATTERY_THRESHOLD,
            "20".toByteArray()
        )
        shizuku.setMetadata(
            macAddress,
            BluetoothMetadata.METADATA_UNTETHERED_LEFT_LOW_BATTERY_THRESHOLD,
            "20".toByteArray()
        )
        shizuku.setMetadata(
            macAddress,
            BluetoothMetadata.METADATA_UNTETHERED_RIGHT_LOW_BATTERY_THRESHOLD,
            "20".toByteArray()
        )
        Log.d(TAG, "Metadata set for apple device ${device.macAddress.toRedactedString()}")
     */
    }
}

// TODO: move out of this file
private enum class EarPresence { NONE, PARTIAL, FULL }

private fun earPresenceOf(components: Set<DeviceComponentState>): EarPresence {
    if (components.isEmpty()) return EarPresence.NONE
    val inEarCount = components.count { it.status == ComponentStatus.IN_EAR }
    return when (inEarCount) {
        0 -> EarPresence.NONE
        components.size -> EarPresence.FULL
        else -> EarPresence.PARTIAL
    }
}
