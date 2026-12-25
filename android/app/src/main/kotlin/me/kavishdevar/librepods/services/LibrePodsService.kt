package me.kavishdevar.librepods.services

import me.kavishdevar.librepods.core.devices.ProximityTrigger
import me.kavishdevar.librepods.core.devices.singleProximityTarget
import androidx.core.content.edit
import me.kavishdevar.librepods.timer.runTimerTask
import me.kavishdevar.librepods.timer.observeTimer
import me.kavishdevar.librepods.billing.BillingManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.buffer
import kotlinx.coroutines.delay
import me.kavishdevar.librepods.core.data.heartrate.alertSample
import me.kavishdevar.librepods.audio.MicrophoneRecorder
import me.kavishdevar.librepods.core.data.recording.RecordingError
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.filterNotNull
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
import android.os.IBinder
import android.os.ParcelUuid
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
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.runningFold
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import me.kavishdevar.librepods.LibrePodsApplication
import me.kavishdevar.librepods.R
import me.kavishdevar.librepods.core.bluetooth.MacAddress
import me.kavishdevar.librepods.core.bluetooth.aacp.types.ControlCommandIdentifier
import me.kavishdevar.librepods.core.bluetooth.aacp.types.MagicKeyType
import me.kavishdevar.librepods.core.bluetooth.ble.BLEManager
import me.kavishdevar.librepods.core.data.apple.AccessoryState
import me.kavishdevar.librepods.core.data.apple.AppleCache
import me.kavishdevar.librepods.core.data.heartrate.HeartRateSample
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
import me.kavishdevar.librepods.data.ListeningTarget
import me.kavishdevar.librepods.data.WidgetDevice
import me.kavishdevar.librepods.data.app.LibrePodsIntents
import me.kavishdevar.librepods.data.listeningTarget
import me.kavishdevar.librepods.data.tileTarget
import me.kavishdevar.librepods.data.widgetTarget
import me.kavishdevar.librepods.presentation.activities.MainActivity
import me.kavishdevar.librepods.presentation.overlays.IslandType
import me.kavishdevar.librepods.presentation.overlays.IslandWindow
import me.kavishdevar.librepods.presentation.overlays.ProximityCardWindow
import me.kavishdevar.librepods.presentation.widgets.BatteryWidget
import me.kavishdevar.librepods.presentation.widgets.NoiseControlWidget
import me.kavishdevar.librepods.presentation.widgets.listeningIcon
import me.kavishdevar.librepods.presentation.widgets.listeningLabel
import me.kavishdevar.librepods.utils.AudioOwner
import me.kavishdevar.librepods.utils.MediaController

private const val TAG = "LibrePodsService"

@SuppressLint("MissingPermission")
class LibrePodsService: Service() {
    private var started = false

    // Window ownership is confined to the main thread. Other devices cannot dismiss or repaint it.
    private var cardOwner: AppleDevice? = null
    private var islandOwner: AppleDevice? = null
    private val shownConnections = mutableSetOf<MacAddress>()
    private val media by lazy {
        MediaController(
            getSystemService(AudioManager::class.java),
            isCurrent = { owner ->
                val device = devices.value[owner.address] as? AppleDevice
                device?.aacp?.sessionId == owner.session && device.connectionState.value == ConnectionState.CONNECTED
            },
            musicPlayed = { attemptConnect(ProximityTrigger.MEDIA_STARTED) }
        )
    }

    private fun AppleDevice.audioOwner() = AudioOwner(macAddress, aacp.sessionId)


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

    private fun CoroutineScope.observeProximity(device: AppleDevice) {
        launch {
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
                    withContext(Dispatchers.Main.immediate) {
                        // A newer report can arrive on the way to the main thread. Never consume
                        // the opening for a report we will not render, even with the same counter.
                        if (devices.value[device.macAddress] !== device || report != device.state.value.lidReport ||
                            enabled != device.settings.value.showBottomSheetPopup ||
                            both != appDataRepository.settings.value.proximityCardSettings.requireBothBudsInCase
                        ) return@withContext
                        val opening = history.observe(report, both)
                        if (boot != null && (opening || (report?.open == false && checkpoint.contains(key)))) {
                            // Only an eligible opening should suppress a replay after process death.
                            checkpoint.edit {
                                if (opening) putString(key, "$boot:${history.counter}") else remove(key)
                            }
                        }
                        if (!enabled || report?.eligible(both) != true) {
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

    internal fun reconnectFromTile(action: TileAction.Reconnect) {
        if (tileAction() != action) return
        val pair = devices.value[action.address] as? AppleDevice ?: return
        requestConnection(pair) { tileAction() == action }
    }

    internal fun cycleListeningMode(target: ListeningTarget) {
        val mode = target.next() ?: return
        serviceCoroutineScope.launch {
            if (listeningTargets.value.values.tileTarget() != target) return@launch
            val device = devices.value[target.address] as? AppleDevice ?: return@launch
            device.aacp.selectListeningMode(mode, target.sessionId, target.current)
        }
    }

    private fun CoroutineScope.observeListeningTarget(device: AppleDevice) {
        launch {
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
    private val audioLinks = AudioLinks(
        CoroutineScope(serviceCoroutineScope.coroutineContext + Dispatchers.Main.immediate),
        session = { address ->
            (devices.value[address] as? AppleDevice)?.let { pair ->
                when (pair.connectionState.value) {
                    ConnectionState.CONNECTING, ConnectionState.CONNECTED -> pair.aacp.linkId
                    else -> null
                }
            }
        },
        released = ::onDeviceDisconnected
    )

    private val irkMap = java.util.concurrent.ConcurrentHashMap<MacAddress, ByteArray>()
    private val encKeyMap = java.util.concurrent.ConcurrentHashMap<MacAddress, ByteArray>()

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

    private val healthConnectClient by lazy {
        (application as LibrePodsApplication).healthConnectClient
    }

    private val islandWindow: IslandWindow by lazy {
        (application as LibrePodsApplication).islandWindow
    }

    private val proximityCardWindow: ProximityCardWindow by lazy {
        (application as LibrePodsApplication).proximityCardWindow
    }

    private var observingCalls = false
    private val calls = CallGestures<AppleDevice>(
        start = { request ->
            request.owner.beginCallGesture(request.session) { answer -> handleCallGesture(request, answer) }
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
            val incoming = ringing && !calls.ringing
            calls.setRinging(ringing)
            if (incoming) attemptConnect(ProximityTrigger.INCOMING_CALL)
            refreshCallGestures()
        }
    }

    private fun AppleDevice.gestureSession(): Long? = aacp.sessionId.takeIf {
        settings.value.headGesturesEnabled && connectionState.value == ConnectionState.CONNECTED &&
            state.value.componentState.any { it.status == ComponentStatus.IN_EAR } &&
            BaseCapability.HEAD_GESTURES in AirPodsSpecs.getSpec(metadata.value.model).baseCapabilities
    }

    private fun CoroutineScope.observeGestureEligibility(device: AppleDevice) {
        launch {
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

    private fun proximityTarget(trigger: ProximityTrigger): AppleDevice? =
        bleManager.getCandidateDevicesForProxConnect().singleProximityTarget(trigger) { it.settings.value }

    private fun attemptConnect(trigger: ProximityTrigger) {
        val target = proximityTarget(trigger) ?: return
        requestConnection(target) {
            val stillActive = when (trigger) {
                ProximityTrigger.INCOMING_CALL -> observingCalls && calls.ringing && canControlCalls()
                ProximityTrigger.MEDIA_STARTED, ProximityTrigger.MEDIA_ALREADY_PLAYING -> media.canTakeOver()
            }
            stillActive && proximityTarget(trigger) === target
        }
    }

    private fun AppleDevice.canAutoConnect(): Boolean {
        val report = state.value
        return settings.value.alwaysConnectWhenAccessoryDisconnected &&
            connectionState.value == ConnectionState.AVAILABLE &&
            report.state == AccessoryState.Disconnected &&
            System.currentTimeMillis() - report.lastDisconnected > 5_000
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
            runTimerTask { (application as LibrePodsApplication).sleepTimers.restore() }
        }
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

        media.start()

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
                LibrePodsIntents.ACTION_STOP_RECORDING -> {
                    val address = intent.getStringExtra(LibrePodsIntents.Extras.MAC_ADDRESS)
                        ?.let { runCatching { MacAddress(it) }.getOrNull() }
                    val id = intent.getStringExtra(LibrePodsIntents.Extras.RECORDING)
                    val session = intent.getLongExtra(LibrePodsIntents.Extras.SESSION, -1L)
                    if (address != null && id != null) serviceCoroutineScope.launch {
                        (devices.value[address] as? AppleDevice)?.aacp?.stopRecording(id, session)
                    }
                }
                LibrePodsIntents.ACTION_SET_ANC_MODE -> {
                    val appWidgetId = intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, -1)
                    val macAddress = intent.getStringExtra(LibrePodsIntents.Extras.MAC_ADDRESS)?.let { runCatching { MacAddress(it) }.getOrNull() }

                    val ancMode = intent.getIntExtra(LibrePodsIntents.Extras.ANC_MODE, -1)
                    val session = intent.getLongExtra(LibrePodsIntents.Extras.SESSION, -1L)
                    if (ancMode in 1..4 && macAddress != null) serviceCoroutineScope.launch {
                        if (intent.hasExtra(AppWidgetManager.EXTRA_APPWIDGET_ID)) {
                            val config = try {
                                val manager = AppWidgetManager.getInstance(this@LibrePodsService)
                                val provider = ComponentName(this@LibrePodsService, NoiseControlWidget::class.java)
                                if (manager.getAppWidgetInfo(appWidgetId)?.provider != provider) return@launch
                                widgetConfigRepository.configs().firstOrNull { it.appWidgetId == appWidgetId }
                            } catch (e: CancellationException) {
                                throw e
                            } catch (_: Exception) {
                                updateWidgets()
                                return@launch
                            }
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
        LibrePodsAccessibilityService.cameraWindow.value = null
        (application as LibrePodsApplication).activeService.compareAndSet(this, null)
        observeCalls(false)
        widgetRefresh.close()
        if (started) {
            unregisterBluetoothReceivers()
            bleManager.stop()
        }
        cardOwner?.let(::closeCard)
        islandOwner?.let(::closeIsland)
        if (started) media.close()
        audioLinks.reset()
        registry.close()
        serviceCoroutineScope.cancel("Service stopped")
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private val registry = AccessoryRegistry<AppleDevice>(
        parent = serviceCoroutineScope,
        restore = ::restoreDevice,
        publish = ::publishDevice,
        connect = { pair -> requestConnection(pair) { audioLinks.attached(pair.macAddress) } },
        retire = ::retireDevice,
        failed = { Log.w(TAG, "Could not restore saved accessory state", it) }
    )

    private val _bluetoothEnabled = MutableStateFlow(false)
    internal val bluetoothEnabled = _bluetoothEnabled.asStateFlow()
    internal fun scanStatus() = bleManager.scanStatus()
    private val deviceSaves = me.kavishdevar.librepods.repository.DeviceSaves {
        Log.w(TAG, "Unable to save device settings", it)
    }
    internal val deviceWriteFailures get() = deviceSaves.failures
    internal fun retryDeviceSave() = deviceSaves.retry()
    internal val loadingDevices get() = registry.loading
    internal val deviceReadFailed get() = registry.readFailed
    internal fun retryDeviceLoad() = registry.retry()

    private val pendingUuids = mutableSetOf<MacAddress>()
    private val aacpUuid = ParcelUuid.fromString("74ec2172-0bad-4d01-8f77-997b2be0722a")

    private fun discover(bluetoothDevice: BluetoothDevice, connected: Boolean) {
        if (bluetoothDevice.bondState != BluetoothDevice.BOND_BONDED) return
        val address = MacAddress(bluetoothDevice.address)
        registry.discover(address, connected) create@{
            val uuids = bluetoothDevice.uuids
            if (uuids == null) {
                if (connected && pendingUuids.add(address) && !bluetoothDevice.fetchUuidsWithSdp()) {
                    pendingUuids.remove(address)
                }
                return@create null
            }
            if (aacpUuid !in uuids) return@create null
            val adapter = getSystemService(BluetoothManager::class.java).adapter ?: return@create null
            AppleDevice(this, adapter, bluetoothDevice, ConnectionState.DISCONNECTED)
        }
    }

    private fun requestConnection(device: Device<*, *, *>, stillWanted: (() -> Boolean)? = null) {
        if (device !is AppleDevice || device.connectionState.value == ConnectionState.CONNECTED) return
        val generation = device.aacp.sessionId
        serviceCoroutineScope.launch {
            if (devices.value[device.macAddress] !== device || !hasBluetoothAccess() ||
                device.aacp.sessionId != generation ||
                runCatching { device.bluetoothDevice.bondState }.getOrNull() != BluetoothDevice.BOND_BONDED) return@launch
            // Recheck after the Bluetooth permission and bond lookup. The user may have disabled
            // the rule or another host may have started a call since the original event.
            if (stillWanted != null && !withContext(Dispatchers.Main.immediate) { stillWanted() }) return@launch
            if (devices.value[device.macAddress] !== device) return@launch
            if (device.connect(generation) && device.settings.value.hrmAlertEnabled) {
                device.aacp.setHeartRateMonitoring(true, device.aacp.sessionId)
            }
        }
    }

    internal fun toggleConnection(device: Device<*, *, *>) {
        if (device !is AppleDevice || devices.value[device.macAddress] !== device) return
        when (device.connectionState.value) {
            ConnectionState.CONNECTED -> {
                val generation = device.aacp.sessionId
                serviceCoroutineScope.launch {
                    if (devices.value[device.macAddress] === device) device.disconnect(generation)
                }
            }
            ConnectionState.AVAILABLE -> requestConnection(device)
            else -> Unit
        }
    }

    private fun onDeviceDisconnected(mac: MacAddress, expectedLink: Long? = null) {
        val device = devices.value[mac] as? AppleDevice
        if (device != null && !device.linkLost(expectedLink)) return
        audioLinks.forget(mac)
        pendingUuids.remove(mac)
        registry.disconnected(mac)
        if (device == null) return
        shownConnections.remove(mac)
        media.release(mac)
        closeCard(device)
        closeIsland(device)
        updateDeviceNotification(device)
    }

    private fun discoverFromAudio(pair: BluetoothDevice) {
        try {
            if (hasBluetoothAccess()) discover(pair, connected = true)
        } catch (_: SecurityException) {
            stopSelf()
        } catch (_: RuntimeException) {
            Log.w(TAG, "Skipping inaccessible audio device")
        }
    }

    private fun loadDevices() {
        val adapter = getSystemService(BluetoothManager::class.java).adapter ?: return
        _bluetoothEnabled.value = runCatching { adapter.isEnabled }.getOrDefault(false)
        if (!_bluetoothEnabled.value) return
        val bonded = runCatching { adapter.bondedDevices }.getOrNull() ?: return
        registry.reconcile(bonded.mapTo(mutableSetOf()) { MacAddress(it.address) })
        audioLinks.start(this, adapter, ::discoverFromAudio)
        for (pair in bonded) {
            try {
                discover(pair, connected = false)
            } catch (_: SecurityException) {
                return
            } catch (e: RuntimeException) {
                Log.w(TAG, "Skipping inaccessible Bluetooth device", e)
            }
        }
    }

    private val bluetoothReceiver = object : BroadcastReceiver() {
        @SuppressLint("MissingPermission")
        override fun onReceive(context: Context?, intent: Intent) {
            if (!hasBluetoothAccess()) {
                stopSelf()
                return
            }
            try {
                onBluetoothEvent(intent)
            } catch (_: SecurityException) {
                stopSelf()
            } catch (e: RuntimeException) {
                Log.w(TAG, "Invalid Bluetooth event", e)
            }
        }

        private fun onBluetoothEvent(intent: Intent) {
            if (intent.action == BluetoothAdapter.ACTION_STATE_CHANGED) {
                when (intent.getIntExtra(BluetoothAdapter.EXTRA_STATE, -1)) {
                    BluetoothAdapter.STATE_ON -> {
                        loadDevices()
                        bleManager.start()
                    }
                    BluetoothAdapter.STATE_TURNING_OFF, BluetoothAdapter.STATE_OFF -> {
                        _bluetoothEnabled.value = false
                        bleManager.stop()
                        cardOwner?.let(::closeCard)
                        islandOwner?.let(::closeIsland)
                        media.release()
                        pendingUuids.clear()
                        audioLinks.reset()
                        registry.adapterOff()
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
                        val address = MacAddress(bluetoothDevice.address)
                        val status = intent.getIntExtra(BluetoothProfile.EXTRA_STATE, -1)
                        val mediaProfile = action == android.bluetooth.BluetoothA2dp.ACTION_CONNECTION_STATE_CHANGED
                        audioLinks.changed(address, if (mediaProfile) BluetoothProfile.A2DP else BluetoothProfile.HEADSET, status)
                        if (status == BluetoothProfile.STATE_CONNECTED) discoverFromAudio(bluetoothDevice)
                        else if (!audioLinks.attached(address)) registry.disconnected(address)
                        val device = devices.value[address] as? AppleDevice ?: return
                        val profile = if (mediaProfile)
                            me.kavishdevar.librepods.data.HealthAudioProfile.MEDIA
                        else me.kavishdevar.librepods.data.HealthAudioProfile.CALLS
                        device.aacp.profileChanged(profile, status)
                        if (mediaProfile && status == BluetoothProfile.STATE_CONNECTED) {
                            if (device.connectionState.value == ConnectionState.CONNECTED &&
                                earPresenceOf(device.state.value.componentState) != EarPresence.NONE) {
                                media.routeReady(device.audioOwner())
                            }
                        }
                    }
                    BluetoothDevice.ACTION_ACL_CONNECTED -> {
                        // A profile connection is authoritative. A bare ACL can just be an SDP query.
                        discover(bluetoothDevice, audioLinks.attached(MacAddress(bluetoothDevice.address)))
                    }
                    BluetoothDevice.ACTION_ACL_DISCONNECTED -> {
                        if (intent.getIntExtra(BluetoothDevice.EXTRA_TRANSPORT, BluetoothDevice.TRANSPORT_AUTO) !=
                            BluetoothDevice.TRANSPORT_LE) onDeviceDisconnected(MacAddress(bluetoothDevice.address))
                    }
                    BluetoothDevice.ACTION_UUID -> {
                        val address = MacAddress(bluetoothDevice.address)
                        pendingUuids.remove(address)
                        if (bluetoothDevice.uuids != null) discover(bluetoothDevice, audioLinks.attached(address))
                    }
                    BluetoothDevice.ACTION_BOND_STATE_CHANGED -> {
                        val mac = MacAddress(bluetoothDevice.address)
                        when (bluetoothDevice.bondState) {
                            BluetoothDevice.BOND_BONDED -> discover(bluetoothDevice, audioLinks.attached(mac))
                            BluetoothDevice.BOND_NONE -> {
                                serviceCoroutineScope.launch {
                                    runTimerTask { (application as LibrePodsApplication).sleepTimers.cancel(mac) }
                                }
                                pendingUuids.remove(mac)
                                audioLinks.forget(mac)
                                registry.remove(mac)
                            }
                        }
                    }
                }
            }
        }
    }

    private val phoneBatteryReceiver = object : BroadcastReceiver() {
        private var last: Pair<Int, Int>? = null
        override fun onReceive(context: Context, intent: Intent) {
            if (!BatteryWidget.phoneEnabled(context)) return
            val sample = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) to
                intent.getIntExtra(BatteryManager.EXTRA_STATUS, BatteryManager.BATTERY_STATUS_UNKNOWN)
            if (sample != last) {
                last = sample
                updateWidgets()
            }
        }
    }

    fun registerBluetoothReceivers() {
        val intentFilter = IntentFilter().apply {
            addAction(BluetoothAdapter.ACTION_STATE_CHANGED)
            addAction(android.bluetooth.BluetoothA2dp.ACTION_CONNECTION_STATE_CHANGED)
            addAction(android.bluetooth.BluetoothHeadset.ACTION_CONNECTION_STATE_CHANGED)
            addAction(BluetoothDevice.ACTION_ACL_CONNECTED)
            addAction(BluetoothDevice.ACTION_ACL_DISCONNECTED)
            addAction(BluetoothDevice.ACTION_UUID)
            addAction(BluetoothDevice.ACTION_BOND_STATE_CHANGED)
        }

        registerReceiver(bluetoothReceiver, intentFilter, RECEIVER_EXPORTED)
        registerReceiver(phoneBatteryReceiver, IntentFilter(Intent.ACTION_BATTERY_CHANGED), RECEIVER_NOT_EXPORTED)
    }

    fun unregisterBluetoothReceivers() {
        unregisterReceiver(bluetoothReceiver)
        unregisterReceiver(phoneBatteryReceiver)
    }

    private suspend fun restoreDevice(device: AppleDevice) {
        val entity = appleRepository.load(device.macAddress)
        if (entity == null) {
            val previous = getSharedPreferences("settings", MODE_PRIVATE).all
            me.kavishdevar.librepods.core.devices.legacySettings(device.macAddress.value, previous)?.let { imported ->
                appleRepository.saveSettings(device.macAddress, imported)
                device.updateSettings { imported }
            }
        } else {
            val cache = entity.cache
            device.loadInitialState(
                state = AppleState(
                    capabilities = cache.capabilities,
                    magicKeys = cache.magicKeys,
                    controlStates = cache.controlStates
                ),
                settings = entity.settings,
                metadata = entity.metadata.takeIf { it.name.isNotBlank() }
                    ?: entity.metadata.copy(name = device.metadata.value.name)
            )
        }
    }

    private fun updateScanKeys(device: AppleDevice) {
        if (devices.value[device.macAddress] !== device) return
        val keys = device.state.value.magicKeys
        keys[MagicKeyType.IRK]?.let { irkMap[device.macAddress] = it }
        keys[MagicKeyType.ENC_KEY]?.let { encKeyMap[device.macAddress] = it }
        bleManager.updateIrkMap(irkMap)
        bleManager.updateEncKeyMap(encKeyMap)
    }

    private fun publishDevice(device: AppleDevice, scope: CoroutineScope) {
        val channel = NotificationChannel(
            "device_${device.macAddress}", device.metadata.value.name, NotificationManager.IMPORTANCE_LOW
        )
        getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        _devices.update { it + (device.macAddress to device) }
        with(scope) {
            observeStorage(device)
            observeProximity(device)
            observeListeningTarget(device)
            observeTimer((application as LibrePodsApplication).sleepTimers, device, listeningTargets) {
                devices.value[device.macAddress] === device && serviceCoroutineScope.isActive
            }
            observeGestureEligibility(device)
            observeStemActions(device)
            observeAudio(device)
            observeAppleState(device)
            observeHeartRate(device)
            observeAppleSettings(device)
            observeAppleMetadata(device)
            observeAppleMicrophoneFrames(device)
            observeConnectionState(device)
        }
        updateScanKeys(device)
    }

    private fun retireDevice(device: AppleDevice) {
        val mac = device.macAddress
        audioLinks.forget(mac)
        media.release(mac)
        _devices.update { it - mac }
        _listeningTargets.update { it - mac }
        shownConnections.remove(mac)
        closeCard(device)
        closeIsland(device)
        irkMap.remove(mac)
        encKeyMap.remove(mac)
        bleManager.forget(mac)
        device.aacp.stopMonitoring()
        getSystemService(NotificationManager::class.java).cancel(mac.toNotificationId())
        refreshCallGestures()
        updateWidgets()
    }

    private fun CoroutineScope.observeStorage(device: AppleDevice) {
        deviceSaves.follow(this, device.settings.value, device.settings) {
            appleRepository.saveSettings(device.macAddress, it)
        }
        deviceSaves.follow(this, device.metadata.value, device.metadata) {
            appleRepository.saveMetadata(device.macAddress, it)
        }
        fun cache(state: AppleState) = AppleCache(state.capabilities, state.magicKeys, state.controlStates)
        val initial = cache(device.state.value)
        val updates = device.state.map(::cache).runningFold(initial) { previous, latest ->
            // Disconnect clears the live controls. Keep the last usable snapshot on disk.
            if (latest.controlStates.isEmpty() && previous.controlStates.isNotEmpty()) {
                latest.copy(controlStates = previous.controlStates)
            } else latest
        }.distinctUntilChanged { before, after ->
            before.capabilities == after.capabilities && before.magicKeys == after.magicKeys &&
                before.controlStates.size == after.controlStates.size && before.controlStates.all { (id, bytes) ->
                    bytes.contentEquals(after.controlStates[id])
                }
        }.filter { it.controlStates.isNotEmpty() || it.magicKeys.isNotEmpty() || it.capabilities.isNotEmpty() }
        deviceSaves.follow(this, initial, updates) {
            appleRepository.saveCache(device.macAddress, it)
        }
    }

    private fun CoroutineScope.observeStemActions(device: AppleDevice) {
        launch {
            me.kavishdevar.librepods.shortcuts.observeStems(
                device, { devices.value[device.macAddress] === device && serviceCoroutineScope.isActive }
            )
        }
    }

    private fun CoroutineScope.observeConnectionState(device: Device<*, *, *>) {
        launch {
            var previousConnectionState = ConnectionState.DISCONNECTED
            device.connectionState.collect { state ->
                withContext(Dispatchers.Main.immediate) {
                    if (cardOwner === device) proximityCardWindow.updateConnectionState(state == ConnectionState.CONNECTED)
                    if (device is AppleDevice && state == ConnectionState.CONNECTED) {
                        showIsland(device)
                    }
                }
                updateWidgets()

                if (previousConnectionState != state) updateDeviceNotification(device)

                if (previousConnectionState == ConnectionState.DISCONNECTED &&
                    state == ConnectionState.AVAILABLE && device is AppleDevice && device.canAutoConnect()
                ) {
                    requestConnection(device) { device.canAutoConnect() }
                }

                previousConnectionState = state
            }
        }
    }

    private fun observeAppSettings() {
        serviceCoroutineScope.launch { BillingManager.provider.isPremium.collect { updateWidgets() } }
        serviceCoroutineScope.launch {
            appDataRepository.settings.map { it.bleScanMode to it.bleReportDelay }
                .distinctUntilChanged()
                .collect { (mode, delay) -> bleManager.configure(mode, delay) }
        }
    }

    private fun CoroutineScope.observeAppleState(device: AppleDevice) {
        launch { device.aacp.historyChanges.collect { updateWidgets() } }
        launch {
            appDataRepository.settings.map { it.debugMode }.distinctUntilChanged()
                .collect(device.aacp::setPacketTracing)
        }
        launch {
            val saved = appDataRepository.state.value
            if (saved.hasConnectedToAACP && saved.firstSuccessfulConnectionTime != null) return@launch
            val receivedAt = device.aacp.firstResponse.filterNotNull().first()
            appDataRepository.updateState {
                it.copy(
                    hasConnectedToAACP = true,
                    firstSuccessfulConnectionTime = it.firstSuccessfulConnectionTime ?: receivedAt
                )
            }
        }
        launch {
            var previousState = device.state.value

            device.state.collect { state ->
                if (state.state != previousState.state) {
                    if (device.canAutoConnect()) {
                        requestConnection(device) { device.canAutoConnect() }
                    } else withContext(Dispatchers.Main.immediate) {
                        if (media.canTakeOver()) attemptConnect(ProximityTrigger.MEDIA_ALREADY_PLAYING)
                    }
                }

                val keysChanged = state.magicKeys != previousState.magicKeys
                if (keysChanged) withContext(Dispatchers.Main.immediate) { updateScanKeys(device) }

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

                if (state.recordingState != previousState.recordingState) {
                    withContext(Dispatchers.Main.immediate) { updateDeviceNotification(device) }
                }
                previousState = state
            }
        }
    }

    private fun CoroutineScope.observeAppleSettings(device: AppleDevice) {
        launch {
            var previousSettings = device.settings.value

            device.settings.collect { settings ->
                if (settings != previousSettings) {
                    Log.i(TAG, "settings changed for device ${device.macAddress.toRedactedString()}")

                    if (!settings.showIslandPopup) withContext(Dispatchers.Main.immediate) { closeIsland(device) }
                    if (settings.showBatteryHistory != previousSettings.showBatteryHistory ||
                        settings.batteryHistoryDays != previousSettings.batteryHistoryDays) updateWidgets()
                }
                previousSettings = settings
            }
        }
    }

    private fun CoroutineScope.observeAppleMetadata(device: AppleDevice) {
        launch {
            var previousMetadata = device.metadata.value

            device.metadata.collect { metadata ->
                if (metadata != previousMetadata) {
                    Log.i(TAG, "metadata changed for device ${device.macAddress.toRedactedString()}")

                    setAppleBluetoothMetadata(device)
                    withContext(Dispatchers.Main.immediate) {
                        if (islandOwner === device && islandWindow.isVisible) {
                            val current = listeningTarget(device.macAddress, device.aacp.sessionId, metadata, device.state.value)
                            islandWindow.updateAccessory(current.sessionId, metadata, current.modes)
                        }
                    }

                    val notificationManager = getSystemService(NotificationManager::class.java)
                    val channel =
                        notificationManager.getNotificationChannel("device_${device.macAddress}")
                    if (channel != null && devices.value[device.macAddress] === device) {
                        channel.name = metadata.name
                        notificationManager.createNotificationChannel(channel)
                    }
                }
                previousMetadata = metadata
            }
        }
    }

    private fun CoroutineScope.observeAppleMicrophoneFrames(device: AppleDevice) {
        launch(Dispatchers.IO) {
            val controls = device.aacp
            for (input in controls.recordingInputs) {
                var error: RecordingError? = null
                try {
                    error = MicrophoneRecorder().record(input.frames, input.recording.file) {
                        controls.recordingProgress(input, it)
                    }
                } finally {
                    controls.recordingFinished(input, error)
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
                        model = metadata.model,
                        session = target.sessionId,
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
                            device.aacp.queueControl(
                                ControlCommandIdentifier.LISTENING_MODE, byteArrayOf(mode.toByte()), target.sessionId
                            )
                        },
                        adaptiveStrength = state.controlStates[ControlCommandIdentifier.AUTO_ANC_STRENGTH]?.getOrNull(0)?.toInt() ?: 50,
                        onAdaptiveStrengthChanged = { strength ->
                            device.aacp.queueControl(
                                ControlCommandIdentifier.AUTO_ANC_STRENGTH, byteArrayOf(strength.toByte()), target.sessionId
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
        if (devices.value[device.macAddress] !== device) return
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
                        val state = device.state.value
                        val recording = state.recordingState.recording
                        if (recording != null && state.recordingState.isRecording) {
                            val stop = Intent(this, LibrePodsService::class.java).apply {
                                action = LibrePodsIntents.ACTION_STOP_RECORDING
                                identifier = "stop/${recording.uuid}"
                                putExtra(LibrePodsIntents.Extras.MAC_ADDRESS, device.macAddress.value)
                                putExtra(LibrePodsIntents.Extras.SESSION, session)
                                putExtra(LibrePodsIntents.Extras.RECORDING, recording.uuid.toString())
                            }
                            updatedNotificationBuilder.setContentText(getString(R.string.recorder_active))
                                .setWhen(recording.createdAt.toEpochMilliseconds())
                                .setUsesChronometer(true)
                                .addAction(R.drawable.ic_power, getString(R.string.recorder_stop),
                                    PendingIntent.getService(this, notificationId, stop, PendingIntent.FLAG_IMMUTABLE))
                        } else {
                            val target = listeningTarget(device.macAddress, session, device.metadata.value, state)
                            for (mode in target.modes) addButton(listeningIcon(mode), listeningLabel(mode), mode)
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
        val widgetMobileBatteryEnabled = BillingManager.provider.isPremium.value && BatteryWidget.phoneEnabled(this)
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

    // Audio events must not queue behind a Room cache write or a notification refresh.
    private fun CoroutineScope.observeAudio(device: AppleDevice) {
        launch(Dispatchers.Main.immediate) {
            var owner: AudioOwner? = null
            var presence = EarPresence.NONE
            var speech = 0
            var detecting = false
            combine(device.connectionState, device.state, device.settings) { connection, state, settings ->
                Triple(connection, state, settings)
            }.collect { (connection, state, settings) ->
                if (devices.value[device.macAddress] !== device) return@collect
                val current = device.audioOwner().takeIf {
                    connection == ConnectionState.CONNECTED && device.connectionState.value == connection
                }
                if (current != owner) {
                    if (owner != null) media.release(device.macAddress)
                    owner = current
                    speech = 0
                    presence = EarPresence.NONE
                    detecting = false
                }
                if (current == null) return@collect

                val controls = state.controlStates
                val ears = settings.earDetectionEnabled &&
                    (controls[ControlCommandIdentifier.EAR_DETECTION_CONFIG]?.firstOrNull()?.toInt() ?: 1) == 1
                val next = earPresenceOf(state.componentState)
                if (!ears && detecting) media.release(device.macAddress)
                if (ears && next != presence) {
                    processComponentStateChange(device, current, presence, next, settings.disconnectWhenNotWearing)
                }
                detecting = ears
                presence = next

                val enabled = (controls[ControlCommandIdentifier.CONVERSATION_DETECT_CONFIG]
                    ?.firstOrNull()?.toInt() ?: 1) == 1
                val phase = if (enabled) state.conversationAwarenessState else 0
                if (phase != speech) {
                    media.conversation(current, phase, settings)
                    speech = phase
                }
            }
        }
    }

    private fun processComponentStateChange(
        device: AppleDevice,
        owner: AudioOwner,
        old: EarPresence,
        new: EarPresence,
        disconnectWhenNotWearing: Boolean
    ) {
        when {
            old == EarPresence.NONE -> {
                showIsland(device = device, type = IslandType.CONNECTED)
                audioLinks.unpark(device.macAddress)
                device.enableAudio()
                device.connectA2dp()
                media.inserted(owner)
            }
            new == EarPresence.NONE -> {
                if (appDataRepository.settings.value.islandSettings.keepCompactVisible) closeIsland(device)
                media.removed(owner)
                if (disconnectWhenNotWearing) {
                    audioLinks.park(device.macAddress, device.aacp.linkId)
                    device.disableAudio()
                    device.disconnectAudio()
                }
            }
            new == EarPresence.FULL -> media.inserted(owner)
            old == EarPresence.FULL -> media.removed(owner)
        }
    }

    private fun CoroutineScope.observeHeartRate(device: AppleDevice) {
        val samples = device.state.map { it.currentHeartRate }.distinctUntilChanged()
        launch {
            samples.collectLatest { sample ->
                if (sample != null) {
                    delay(15_000)
                    device.aacp.expireHeartRate(sample)
                }
            }
        }
        // The initial generation is unique per registered pair and stays stable across reconnects.
        val tag = "hrm/${device.aacp.sessionId}"
        launch(Dispatchers.Main.immediate) {
            val manager = getSystemService(NotificationManager::class.java)
            try {
                combine(device.state, device.settings, device.connectionState) { state, settings, connection ->
                    state.alertSample(settings, connection == ConnectionState.CONNECTED)
                }.distinctUntilChanged().collect { sample ->
                    if (devices.value[device.macAddress] !== device) return@collect
                    if (sample == null) manager.cancel(tag, 999) else showHeartRateAlert(tag, device, sample)
                }
            } finally {
                manager.cancel(tag, 999)
            }
        }
        launch(Dispatchers.IO) {
            samples.filterNotNull()
                .map { it to device.settings.value.keepHeartRateHistory }
                .buffer(32)
                .collect { (sample, saveLocally) ->
                    if (saveLocally) {
                        try {
                            heartRateRepository.insert(device.macAddress, sample) {
                                device.settings.value.keepHeartRateHistory
                            }
                        } catch (e: CancellationException) {
                            throw e
                        } catch (_: Exception) {
                            Log.w(TAG, "Could not store a heart rate sample")
                        }
                    }
                    syncHeartRate(sample, device.state.value.heartRateInterval)
                }
        }
    }

    private fun showHeartRateAlert(tag: String, device: AppleDevice, sample: HeartRateSample) {
        if (checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
        val notification = NotificationCompat.Builder(this, "hrm_alert")
            .setSmallIcon(R.drawable.ic_pulse_alert)
            .setContentTitle(getString(R.string.high_heart_rate))
            .setContentText(getString(R.string.high_heart_rate_notification_text, sample.bpm))
            .setSubText(device.metadata.value.name)
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setVisibility(NotificationCompat.VISIBILITY_SECRET)
            .setOnlyAlertOnce(true)
            .setTimeoutAfter(15_000)
            .build()
        try {
            getSystemService(NotificationManager::class.java).notify(tag, 999, notification)
        } catch (_: SecurityException) {
            Log.w(TAG, "Heart rate notification permission revoked")
        }
    }

    private suspend fun syncHeartRate(sample: HeartRateSample, interval: Duration) {
        try {
            val client = healthConnectClient ?: return
            val permission = HealthPermission.getWritePermission(HeartRateRecord::class)
            if (permission !in client.permissionController.getGrantedPermissions()) return
            val observed = sample.timestamp.toJavaInstant()
            val offset = ZoneOffset.systemDefault().rules.getOffset(observed)
            val end = observed.plusMillis(1)
            val record = HeartRateRecord(
                startTime = end.minusMillis(interval.inWholeMilliseconds.coerceAtLeast(1)),
                endTime = end,
                startZoneOffset = offset,
                endZoneOffset = offset,
                samples = listOf(HeartRateRecord.Sample(time = observed, beatsPerMinute = sample.bpm.toLong())),
                metadata = androidx.health.connect.client.records.metadata.Metadata.autoRecorded(
                    device = androidx.health.connect.client.records.metadata.Device(
                        type = androidx.health.connect.client.records.metadata.Device.TYPE_HEARABLE
                    )
                )
            )
            client.insertRecords(listOf(record))
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            Log.w(TAG, "Health Connect write unavailable")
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
