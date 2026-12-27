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
import android.os.Build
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
import android.os.SystemClock
import android.provider.Settings
import android.telecom.TelecomManager
import android.telecom.VideoProfile
import android.telephony.TelephonyCallback
import android.telephony.TelephonyManager
import android.util.Log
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
import me.kavishdevar.librepods.core.bluetooth.aacp.ConversationLevel
import me.kavishdevar.librepods.core.bluetooth.aacp.ControlRecovery
import me.kavishdevar.librepods.core.bluetooth.aacp.types.MagicKeyType
import me.kavishdevar.librepods.core.bluetooth.ble.BLEManager
import me.kavishdevar.librepods.core.data.apple.AppleCache
import me.kavishdevar.librepods.core.data.apple.BuddyState
import me.kavishdevar.librepods.core.data.apple.HeadMediaActions
import me.kavishdevar.librepods.core.data.heartrate.HeartRateSample
import me.kavishdevar.librepods.core.devices.AirPodsSpecs
import me.kavishdevar.librepods.core.devices.AirPodsModel
import me.kavishdevar.librepods.core.devices.AppleDevice
import me.kavishdevar.librepods.core.devices.AppleSettings
import me.kavishdevar.librepods.core.devices.AppleState
import me.kavishdevar.librepods.core.devices.AudioOwnership
import me.kavishdevar.librepods.core.devices.WearRelease
import me.kavishdevar.librepods.core.devices.BaseCapability
import me.kavishdevar.librepods.core.devices.BatteryComponent
import me.kavishdevar.librepods.core.devices.BatteryStatus
import me.kavishdevar.librepods.core.devices.CallGestures
import me.kavishdevar.librepods.core.devices.ComponentStatus
import me.kavishdevar.librepods.core.devices.ConnectionState
import me.kavishdevar.librepods.core.devices.Device
import me.kavishdevar.librepods.core.devices.DeviceComponent
import me.kavishdevar.librepods.core.devices.LidHistory
import me.kavishdevar.librepods.core.devices.format
import me.kavishdevar.librepods.core.devices.hasSameState
import me.kavishdevar.librepods.core.devices.isUsable
import me.kavishdevar.librepods.data.ListeningTarget
import me.kavishdevar.librepods.data.WidgetDevice
import me.kavishdevar.librepods.data.app.LibrePodsIntents
import me.kavishdevar.librepods.data.hasActiveCall
import me.kavishdevar.librepods.data.listeningTarget
import me.kavishdevar.librepods.data.tileTarget
import me.kavishdevar.librepods.data.widgetTarget
import me.kavishdevar.librepods.presentation.activities.MainActivity
import me.kavishdevar.librepods.presentation.overlays.ConnectionIsland
import me.kavishdevar.librepods.presentation.overlays.ConnectionIsland.Event as IslandEvent
import me.kavishdevar.librepods.presentation.overlays.ProximityCardSession
import me.kavishdevar.librepods.presentation.overlays.ServiceOverlays
import me.kavishdevar.librepods.presentation.widgets.BatteryWidget
import me.kavishdevar.librepods.presentation.widgets.WidgetUpdates
import me.kavishdevar.librepods.presentation.widgets.batteryViews
import me.kavishdevar.librepods.presentation.widgets.phoneReading
import me.kavishdevar.librepods.presentation.widgets.NoiseControlWidget
import me.kavishdevar.librepods.presentation.widgets.listeningIcon
import me.kavishdevar.librepods.presentation.widgets.listeningLabel
import me.kavishdevar.librepods.utils.AudioOwner
import me.kavishdevar.librepods.utils.EarPresence
import me.kavishdevar.librepods.utils.MediaController
import me.kavishdevar.librepods.utils.PlaybackReport
import me.kavishdevar.librepods.utils.playbackReports

private const val TAG = "LibrePodsService"

internal data class ConversationVolumeControl(
    val unconfirmed: Boolean = false,
    val restore: (() -> Unit)? = null
)

@SuppressLint("MissingPermission")
class LibrePodsService: Service() {
    private var started = false

    // Window ownership is confined to the main thread. Other devices cannot dismiss or repaint it.
    private class DeviceCard(val owner: AppleDevice, val session: ProximityCardSession)
    private var activeCard: DeviceCard? = null
    private val media by lazy {
        MediaController(
            getSystemService(AudioManager::class.java),
            isCurrent = { owner ->
                val device = devices.value[owner.address] as? AppleDevice
                device?.aacp?.sessionId == owner.session && device.connectionState.value == ConnectionState.CONNECTED
            },
            interactiveUnlocked = {
                val lock = getSystemService(android.app.KeyguardManager::class.java)
                getSystemService(android.os.PowerManager::class.java).isInteractive &&
                    !lock.isKeyguardLocked && !lock.isDeviceLocked
            },
            mayResumeA2dp = audioLinks::mayResumeA2dp,
            musicPlayed = { attemptConnect(ProximityTrigger.MEDIA_STARTED) }
        )
    }

    private fun AppleDevice.audioOwner() = AudioOwner(macAddress, aacp.sessionId)

    internal fun conversationVolume(device: AppleDevice) = combine(
        media.unconfirmedVolume, media.volumeRestore, device.connectionState, device.connectionNumber
    ) { warning, request, state, _ ->
        if (state != ConnectionState.CONNECTED || devices.value[device.macAddress] !== device)
            return@combine null
        val owner = device.audioOwner()
        when {
            request != null && request.owner == owner -> ConversationVolumeControl {
                val live = device.state.value
                if (devices.value[device.macAddress] === device && owner == device.audioOwner() &&
                    live.owns && !live.hasActiveCall()) media.restoreConversationVolume(request)
            }
            warning == owner -> ConversationVolumeControl(unconfirmed = true)
            else -> null
        }
    }.distinctUntilChanged()


    private fun closeCard(device: AppleDevice) {
        val card = activeCard ?: return
        if (card.owner !== device) return
        activeCard = null
        card.session.close()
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
                        } else if (opening && canShowOverlay()) {
                            val session = overlays.card.show(
                                name = device.metadata.value.name,
                                batteries = device.state.value.battery,
                                spec = AirPodsSpecs.getSpec(device.metadata.value.model),
                                onConnect = { if (devices.value[device.macAddress] === device) requestConnection(device) },
                                airPodsConnected = device.connectionState.value == ConnectionState.CONNECTED
                            )
                            activeCard = DeviceCard(device, session)
                        }
                    }
                }
        }
    }

    private val _devices = MutableStateFlow<Map<MacAddress, Device<*, *, *>>>(emptyMap())
    val devices = _devices.asStateFlow()

    private val _listeningTargets = MutableStateFlow<Map<MacAddress, ListeningTarget>>(emptyMap())
    internal val listeningTargets = _listeningTargets.asStateFlow()

    internal val tileCallActive get() = media.callActive

    internal fun reconnectFromTile(action: TileAction.Reconnect, tappedAt: Long) {
        if (action.audio == Reconnect.Pending || tileAction() != action) return
        val pair = devices.value[action.address] as? AppleDevice ?: return
        connectFromUser(pair, action.nearby) {
            // A call that started and ended during unlock must still invalidate the tap.
            !media.callBlocked(tappedAt) && devices.value[action.address] === pair &&
                action.stillTargets(tileAction())
        }
    }

    internal fun toggleFromLauncher() = runListeningShortcut(serviceCoroutineScope)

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
                widgetRefresh.request()
                if (target != null) updateDeviceNotification(device)
            }
        }
    }

    private val serviceCoroutineScope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private val mainScope = CoroutineScope(serviceCoroutineScope.coroutineContext + Dispatchers.Main.immediate)
    private lateinit var audioReleases: AudioReleases
    private val audioLinks = AudioLinks(
        mainScope,
        session = { address ->
            (devices.value[address] as? AppleDevice)?.let { pair ->
                when (pair.connectionState.value) {
                    ConnectionState.CONNECTING, ConnectionState.CONNECTED -> pair.aacp.linkId
                    else -> null
                }
            }
        },
        clock = SystemClock::elapsedRealtime,
        observed = { address, profile, evidence ->
            (devices.value[address] as? AppleDevice)?.aacp?.profileChanged(profile, evidence)
        },
        wearRelease = { address, profile ->
            (devices.value[address] as? AppleDevice)?.audioProfiles?.releaseState(profile) ?: WearRelease.NONE
        },
        released = ::onDeviceDisconnected
    )
    private val reconnects = AudioReconnects(mainScope, audioLinks)
    internal val audioReconnects get() = reconnects.cards

    internal fun refreshAudioControls() {
        if (Build.VERSION.SDK_INT >= 37 && bluetoothEnabled.value) reconnects.refresh { audioControls() }
    }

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

            options = appDataRepository.settings.value.bleOptions(),

            getDevices = { devices.value },

            irkMap = irkMap,
            encKeyMap = encKeyMap
        )
    }

    private val healthConnectClient by lazy {
        (application as LibrePodsApplication).healthConnectClient
    }

    private val overlays by lazy(LazyThreadSafetyMode.NONE) {
        ServiceOverlays(mainScope, applicationContext, LibrePodsAccessibilityService.instance, appDataRepository.settings)
    }
    private val connectionIsland = ConnectionIsland({ overlays.island }, ::canShowOverlay) {
        startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    private fun canShowOverlay() =
        LibrePodsAccessibilityService.instance.value != null || Settings.canDrawOverlays(this)

    private var observingCalls = false
    private val calls = CallGestures<AppleDevice>(
        start = { request ->
            val target = request.target
            target.owner.beginCallGesture(target.session, target.gestures) { answer ->
                handleCallGesture(request, answer)
            }
        },
        stop = AppleDevice::endCallGesture
    )

    private val telephonyCallback = object : TelephonyCallback(), TelephonyCallback.CallStateListener {
        override fun onCallStateChanged(state: Int) {
            if (!observingCalls) return
            media.phoneCallChanged(state != TelephonyManager.CALL_STATE_IDLE)
            val ringing = state == TelephonyManager.CALL_STATE_RINGING
            val incoming = ringing && !calls.ringing
            calls.setRinging(ringing)
            if (incoming) attemptConnect(ProximityTrigger.INCOMING_CALL)
            refreshCallGestures()
        }
    }

    private fun AppleState.worn() = componentState.any { it.status == ComponentStatus.IN_EAR }

    internal fun startHeadMedia(device: AppleDevice, actions: HeadMediaActions): HeadMediaSession? {
        if (!actions.directions.enabled) return null
        val model = device.metadata.value.model
        if (model == AirPodsModel.UNKNOWN ||
            BaseCapability.HEAD_GESTURES !in AirPodsSpecs.getSpec(model).baseCapabilities) return null
        val owner = device.audioOwner()
        val armedAt = SystemClock.elapsedRealtime()
        val premium = BillingManager.provider.isPremium
        fun AppleState.eligible() = headTrackingState == BuddyState.ACTIVE && worn() && !hasActiveCall()
        fun current() = devices.value[owner.address] === device && device.aacp.sessionId == owner.session &&
            device.metadata.value.model == model &&
            device.connectionState.value == ConnectionState.CONNECTED && device.state.value.eligible() &&
            device.settings.value.headMediaActions == actions && premium.value && !media.callBlocked(armedAt)

        if (!current() || !media.canStartHeadMedia(owner)) return null
        val interrupted = combine(
            media.callActive,
            device.state.map { it.eligible() }.distinctUntilChanged(),
            device.connectionState, premium, device.connectionNumber
        ) { busy, eligible, state, paid, _ ->
            busy || !eligible || state != ConnectionState.CONNECTED || !paid || !current()
        }
        return HeadMediaSession(
            actions, device.headTracking.motionReport, interrupted, ::current,
            send = { action, receivedAt, valid -> media.headMedia(owner, action, receivedAt, valid) }
        )
    }

    private fun AppleDevice.gestureTarget(): CallGestures.Target<AppleDevice>? {
        val gestures = settings.value.activeCallGestures
        if (!gestures.enabled || connectionState.value != ConnectionState.CONNECTED || !state.value.worn()) return null
        if (BaseCapability.HEAD_GESTURES !in AirPodsSpecs.getSpec(metadata.value.model).baseCapabilities) return null
        return CallGestures.Target(this, aacp.sessionId, gestures)
    }

    private fun CoroutineScope.observeGestureEligibility(device: AppleDevice) {
        launch {
            combine(
                device.state.map { it.worn() }.distinctUntilChanged(),
                device.settings.map { it.activeCallGestures }.distinctUntilChanged(),
                device.metadata.map { it.model }.distinctUntilChanged(),
                device.connectionState,
                device.connectionNumber
            ) { _, _, _, _, _ -> device.gestureTarget() }.distinctUntilChanged().collect {
                withContext(Dispatchers.Main.immediate) { refreshCallGestures() }
            }
        }
    }

    private fun refreshCallGestures() {
        if (!calls.ringing) return
        calls.reconcile(devices.value.values.mapNotNull { (it as? AppleDevice)?.gestureTarget() })
    }

    @Suppress("DEPRECATION")
    private fun handleCallGesture(request: CallGestures.Request<AppleDevice>, answer: Boolean): Boolean {
        refreshCallGestures()
        if (!canControlCalls()) {
            observeCalls(false)
            return false
        }
        if (!calls.consume(request, answer)) return false
        return try {
            // A queued gesture can arrive just after the user answers on the phone.
            val state = getSystemService(TelephonyManager::class.java)?.callState
            if (state != TelephonyManager.CALL_STATE_RINGING) return false
            val telecom = getSystemService(TelecomManager::class.java) ?: return false
            if (answer) telecom.acceptRingingCall(VideoProfile.STATE_AUDIO_ONLY)
            else if (!telecom.endCall()) return false
            Toast.makeText(this, if (answer) R.string.call_accepted else R.string.call_rejected, Toast.LENGTH_SHORT).show()
            true
        } catch (e: RuntimeException) {
            Log.w(TAG, "Call control unavailable", e)
            false
        }
    }

    fun observeCalls(enabled: Boolean = canControlCalls()) {
        if (enabled == observingCalls) return
        if (!enabled) media.phoneCallChanged(false)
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
            ?.takeUnless { trigger == ProximityTrigger.MEDIA_ALREADY_PLAYING && audioReleases.suppress(it.macAddress, null) }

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

    private fun AppleDevice.nearbyReport(): NearbyReport {
        val report = state.value
        return NearbyReport(
            aacp.sessionId, connectionState.value, settings.value.alwaysConnectWhenAccessoryDisconnected,
            report.state, report.lidReport?.open, report.lastDisconnected
        )
    }

    private fun CoroutineScope.observeAutomaticConnection(device: AppleDevice) {
        val rule = NearbyConnection(
            scope = CoroutineScope(coroutineContext + Dispatchers.Main.immediate),
            read = { device.nearbyReport() },
            hasLocalAudio = {
                audioLinks.attached(device.macAddress) || withContext(Dispatchers.IO) {
                    // Recover a missed profile broadcast using public Android audio outputs.
                    // A generic ACL can be a temporary SDP query or a different transport.
                    try {
                        getSystemService(AudioManager::class.java).getDevices(AudioManager.GET_DEVICES_OUTPUTS)
                            .any { device.macAddress.matchesAudioOutput(it.type, it.address) }
                    } catch (_: RuntimeException) {
                        false
                    }
                }
            },
            connect = { stillWanted -> requestConnection(device, stillWanted = stillWanted) },
            suppressAfterRelease = { lidOpen -> audioReleases.suppress(device.macAddress, lidOpen) }
        )
        launch {
            combine(
                device.connectionState,
                device.settings.map { it.alwaysConnectWhenAccessoryDisconnected }.distinctUntilChanged(),
                device.state.distinctUntilChanged { old, new ->
                    old.state == new.state && old.lidReport?.open == new.lidReport?.open &&
                        old.lastDisconnected == new.lastDisconnected
                }
            ) { _, _, _ -> Unit }.collect {
                withContext(Dispatchers.Main.immediate) { rule.changed() }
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
            audioReleases = withContext(Dispatchers.IO) { AudioReleases.load(applicationContext) }
            if (hasBluetoothAccess()) startMonitoring() else stopSelf()
        }
    }

    private fun startMonitoring() {
        started = true
        val app = application as LibrePodsApplication
        app.activeService.value = this
        serviceCoroutineScope.launch {
            runTimerTask { app.sleepTimers.restore() }
        }
        serviceCoroutineScope.launch {
            widgetRefresh.collect {
                try {
                    app.widgetPublisher.publish(this@LibrePodsService) { renderWidgets() }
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
        val app = application as LibrePodsApplication
        if (app.activeService.compareAndSet(this, null)) app.widgetPublisher.redrawOffline()
        observeCalls(false)
        widgetRefresh.close()
        if (started) {
            unregisterBluetoothReceivers()
            bleManager.stop()
        }
        activeCard?.owner?.let(::closeCard)
        connectionIsland.clear()
        if (started) media.close()
        reconnects.reset()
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
        connect = { pair -> requestConnection(pair, fromProfile = true) },
        retire = ::retireDevice,
        failed = { Log.w(TAG, "Could not restore saved accessory state", it) }
    )

    private val _bluetoothEnabled = MutableStateFlow(false)
    internal val bluetoothEnabled = _bluetoothEnabled.asStateFlow()
    internal fun scanStatus() = bleManager.scanStatus()
    internal val scanState get() = bleManager.scanState
    private val deviceSaves = me.kavishdevar.librepods.repository.DeviceSaves {
        Log.w(TAG, "Unable to save device settings", it)
    }
    internal val deviceWriteFailures get() = deviceSaves.failures
    internal fun retryDeviceSave() = deviceSaves.retry()
    internal val loadingDevices get() = registry.loading
    internal val deviceReadFailed get() = registry.readFailed
    internal fun retryDeviceLoad() = registry.retry()

    private val accessoryServices = AccessoryServices()
    internal val audioCheck get() = audioLinks.deviceCheck.status

    /** Empty list only. Recheck paired audio without starting a scan or connecting a new profile. */
    internal fun checkConnectedAudio() {
        if (!bluetoothEnabled.value || devices.value.isNotEmpty() || registry.loading.value ||
            registry.readFailed.value || (application as LibrePodsApplication).activeService.value !== this) return
        val adapter = getSystemService(BluetoothManager::class.java)?.adapter
        audioLinks.deviceCheck.start(
            read = { profile ->
                if (adapter == null || !hasBluetoothAccess()) null else bondedAudio(adapter, profile)
            },
            inspect = inspect@{ address, current ->
                val pair = adapter?.getRemoteDevice(address.value) ?: return@inspect ControlReport.UNKNOWN
                if (!audioLinks.attached(address)) return@inspect ControlReport.UNKNOWN
                accessoryServices.inspect(this, pair, current) { discoverFromAudio(pair) }
            }
        )
    }

    private fun discover(bluetoothDevice: BluetoothDevice, fromProfile: Boolean = false, result: Intent? = null) {
        if (bluetoothDevice.bondState != BluetoothDevice.BOND_BONDED) return
        val address = MacAddress(bluetoothDevice.address)
        val event = audioLinks.discovery(address, fromProfile)
        registry.discover(address, event) create@{
            val supported = accessoryServices.supportsAacp(
                address, event.attached, result, cached = { bluetoothDevice.uuids }, fetch = bluetoothDevice::fetchUuidsWithSdp
            )
            if (!supported) return@create null
            val adapter = getSystemService(BluetoothManager::class.java).adapter ?: return@create null
            AppleDevice(this, adapter, bluetoothDevice, ConnectionState.DISCONNECTED)
        }
    }

    private fun paired(device: AppleDevice) = hasBluetoothAccess() &&
        runCatching { device.bluetoothDevice.bondState }.getOrNull() == BluetoothDevice.BOND_BONDED

    private fun requestConnection(
        device: Device<*, *, *>,
        fromProfile: Boolean = false,
        stillWanted: (suspend () -> Boolean)? = null
    ) {
        if (device !is AppleDevice || device.connectionState.value == ConnectionState.CONNECTED) return
        val generation = device.aacp.sessionId
        serviceCoroutineScope.launch {
            if (devices.value[device.macAddress] !== device || device.aacp.sessionId != generation ||
                !paired(device)) return@launch
            // Recheck after the Bluetooth permission and bond lookup. The user may have disabled
            // the rule or another host may have started a call since the original event.
            if (fromProfile && !withContext(Dispatchers.Main.immediate) {
                audioLinks.attached(device.macAddress)
            }) return@launch
            if (stillWanted != null && !withContext(Dispatchers.Main.immediate) { stillWanted() }) return@launch
            if (devices.value[device.macAddress] !== device || !device.connect(generation)) return@launch
            afterConnection(device, generation, fromProfile)
        }
    }

    private suspend fun afterConnection(device: AppleDevice, generation: Long, fromProfile: Boolean) {
        val connectedSession = device.aacp.sessionId
        fun current() = devices.value[device.macAddress] === device && device.aacp.linkId == generation
        if (!current()) return
        if (fromProfile) withContext(Dispatchers.Main.immediate) {
            // The pre-handshake generation is this socket's stable linkId. A late completion
            // must never start a grace period on a replacement or a manual connection.
            if (current()) audioLinks.connectedFromProfile(device.macAddress, generation)
        }
        if (device.settings.value.hrmAlertEnabled) withContext(Dispatchers.IO) {
            if (current() && device.settings.value.hrmAlertEnabled) {
                device.aacp.setHeartRateMonitoring(true, connectedSession)
            }
        }
    }

    internal fun recoverControls(device: AppleDevice, retry: ControlRecovery) {
        val address = device.macAddress
        mainScope.launch {
            val opened = device.recoverWhileAttached(
                retry,
                current = { tappedAt ->
                    serviceCoroutineScope.isActive && bluetoothEnabled.value && devices.value[address] === device &&
                        !media.callBlocked(tappedAt)
                },
                attached = { audioLinks.attached(address) },
                paired = { paired(device) }
            )
            if (devices.value[address] !== device) return@launch
            if (opened != null) {
                afterConnection(device, opened, fromProfile = true)
                return@launch
            }
            // A late reply or a replacement can silently invalidate an old dialog.
            val reason = when {
                device.connectionState.value == ConnectionState.DISCONNECTED -> R.string.control_recovery_failed
                device.aacp.controlRecovery.value !== retry -> return@launch
                !audioLinks.attached(address) -> R.string.control_recovery_audio
                else -> R.string.control_recovery_busy
            }
            Toast.makeText(this@LibrePodsService, reason, Toast.LENGTH_LONG).show()
        }
    }

    private fun connectFromUser(pair: AppleDevice, nearby: Boolean, current: () -> Boolean) {
        reconnects.connect(
            pair.macAddress, nearby, current,
            submit = { connectAudio(pair.bluetoothDevice, current) },
            openControl = { fromProfile -> requestConnection(pair, fromProfile) { current() } }
        )
    }

    internal fun toggleConnection(device: AppleDevice, shown: ConnectionState, generation: Long) {
        if (devices.value[device.macAddress] !== device || device.connectionState.value != shown ||
            device.aacp.sessionId != generation) return
        when (shown) {
            ConnectionState.CONNECTED -> {
                serviceCoroutineScope.launch {
                    if (devices.value[device.macAddress] === device) device.disconnect(generation)
                }
            }
            ConnectionState.AVAILABLE, ConnectionState.DISCONNECTED -> {
                val address = device.macAddress
                connectFromUser(device, shown == ConnectionState.AVAILABLE) {
                    bluetoothEnabled.value && devices.value[address] === device &&
                        device.aacp.sessionId == generation && device.connectionState.value == shown
                }
            }
            else -> Unit
        }
    }

    private fun onDeviceDisconnected(mac: MacAddress, expectedLink: Long? = null) {
        val device = devices.value[mac] as? AppleDevice
        val lidOpen = device?.state?.value?.lidReport?.open == true
        if (device != null && !device.linkLost(expectedLink)) return
        // Only a confirmed last-profile release carries a link ID. A subsequent
        // ACL loss must not reset the deadline, and a stale link must never set it.
        if (expectedLink != null && device != null) audioReleases.remember(mac, lidOpen)
        reconnects.lost(mac)
        audioLinks.forget(mac)
        accessoryServices.forget(mac)
        registry.disconnected(mac)
        if (device == null) return
        connectionIsland.forget(mac)
        media.release(mac)
        closeCard(device)
        updateDeviceNotification(device)
    }

    private fun discoverFromAudio(pair: BluetoothDevice) {
        try {
            if (hasBluetoothAccess()) {
                val address = MacAddress(pair.address)
                audioReleases.clear(address)
                reconnects.connected(address)
                discover(pair, fromProfile = true)
            }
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
                discover(pair)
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
                        activeCard?.owner?.let(::closeCard)
                        connectionIsland.clear()
                        media.release()
                        accessoryServices.reset()
                        reconnects.reset()
                        audioLinks.reset()
                        registry.adapterOff()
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
                        if (!bluetoothEnabled.value) return
                        val address = MacAddress(bluetoothDevice.address)
                        val status = intent.getIntExtra(BluetoothProfile.EXTRA_STATE, -1)
                        val mediaProfile = action == android.bluetooth.BluetoothA2dp.ACTION_CONNECTION_STATE_CHANGED
                        val profileId = if (mediaProfile) BluetoothProfile.A2DP else BluetoothProfile.HEADSET
                        (devices.value[address] as? AppleDevice)?.audioProfiles?.profileChanged(profileId, status)
                        reconnects.changed(address, profileId, status) { discoverFromAudio(bluetoothDevice) }
                        if (!audioLinks.attached(address)) {
                            accessoryServices.forget(address)
                            registry.disconnected(address)
                        }
                        val device = devices.value[address] as? AppleDevice ?: return
                        if (mediaProfile && status == BluetoothProfile.STATE_CONNECTED) {
                            if (device.connectionState.value == ConnectionState.CONNECTED &&
                                device.state.value.componentState.any { it.status == ComponentStatus.IN_EAR }) {
                                media.routeReady(device.audioOwner())
                            }
                        }
                    }
                    BluetoothDevice.ACTION_ACL_CONNECTED -> {
                        // A profile connection is authoritative. A bare ACL can just be an SDP query.
                        discover(bluetoothDevice)
                    }
                    BluetoothDevice.ACTION_ACL_DISCONNECTED -> {
                        if (intent.getIntExtra(BluetoothDevice.EXTRA_TRANSPORT, BluetoothDevice.TRANSPORT_AUTO) !=
                            BluetoothDevice.TRANSPORT_LE) onDeviceDisconnected(MacAddress(bluetoothDevice.address))
                    }
                    BluetoothDevice.ACTION_UUID -> discover(bluetoothDevice, result = intent)
                    BluetoothDevice.ACTION_BOND_STATE_CHANGED -> {
                        val mac = MacAddress(bluetoothDevice.address)
                        when (bluetoothDevice.bondState) {
                            BluetoothDevice.BOND_BONDED -> discover(bluetoothDevice)
                            BluetoothDevice.BOND_NONE -> {
                                serviceCoroutineScope.launch {
                                    runTimerTask { (application as LibrePodsApplication).sleepTimers.cancel(mac) }
                                }
                                accessoryServices.forget(mac)
                                reconnects.forget(mac)
                                audioReleases.clear(mac)
                                audioLinks.forget(mac)
                                registry.remove(mac)
                            }
                        }
                    }
                }
            }
        }
    }

    private val lastScreenOn = MutableStateFlow(0L)
    private val phoneReceiver = object : BroadcastReceiver() {
        private var last: Pair<Int, Int>? = null
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.action == Intent.ACTION_SCREEN_ON) {
                lastScreenOn.value = SystemClock.elapsedRealtime()
                return
            }
            if (!BatteryWidget.phoneEnabled(context)) return
            val sample = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) to
                intent.getIntExtra(BatteryManager.EXTRA_STATUS, BatteryManager.BATTERY_STATUS_UNKNOWN)
            if (sample != last) {
                last = sample
                widgetRefresh.request()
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
        val phoneEvents = IntentFilter(Intent.ACTION_BATTERY_CHANGED).apply {
            addAction(Intent.ACTION_SCREEN_ON)
        }
        registerReceiver(phoneReceiver, phoneEvents, RECEIVER_NOT_EXPORTED)
    }

    fun unregisterBluetoothReceivers() {
        unregisterReceiver(bluetoothReceiver)
        unregisterReceiver(phoneReceiver)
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
        audioLinks.deviceCheck.reset()
        val channel = NotificationChannel(
            "device_${device.macAddress}", device.metadata.value.name, NotificationManager.IMPORTANCE_LOW
        )
        getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        _devices.update { it + (device.macAddress to device) }
        audioLinks.reportConnections(device.macAddress)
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
            observeAutomaticConnection(device)
        }
        updateScanKeys(device)
    }

    private fun retireDevice(device: AppleDevice) {
        val mac = device.macAddress
        reconnects.forget(mac)
        audioLinks.forget(mac)
        media.release(mac)
        _devices.update { it - mac }
        _listeningTargets.update { it - mac }
        connectionIsland.forget(mac)
        closeCard(device)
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
            me.kavishdevar.librepods.shortcuts.observeStems(device, media) {
                devices.value[device.macAddress] === device && serviceCoroutineScope.isActive
            }
        }
    }

    private fun CoroutineScope.observeConnectionState(device: AppleDevice) {
        launch {
            var previousConnectionState = ConnectionState.DISCONNECTED
            // A fast reconnect can conflate DISCONNECTED and CONNECTED in a
            // StateFlow. Include the generation to replace a previous session's UI.
            val changes = combine(device.connectionState, device.connectionNumber) { state, generation -> state to generation }
            changes.collect { (state, generation) ->
                withContext(Dispatchers.Main.immediate) {
                    if (devices.value[device.macAddress] !== device || generation != device.connectionNumber.value ||
                        state != device.connectionState.value) return@withContext
                    activeCard?.takeIf { it.owner === device }?.session
                        ?.updateConnectionState(state == ConnectionState.CONNECTED)
                    refreshIsland(device)
                }
                widgetRefresh.request()

                if (previousConnectionState != state) updateDeviceNotification(device)

                previousConnectionState = state
            }
        }
    }

    private fun observeAppSettings() {
        serviceCoroutineScope.launch { BillingManager.provider.isPremium.collect { widgetRefresh.request() } }
        serviceCoroutineScope.launch {
            appDataRepository.settings.map { it.bleOptions() }
                .distinctUntilChanged()
                .collect(bleManager::configure)
        }
    }

    private fun CoroutineScope.observeAppleState(device: AppleDevice) {
        launch { device.aacp.historyChanges.collect { widgetRefresh.request() } }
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
                if (state.state != previousState.state && !device.nearbyReport().canStart(System.currentTimeMillis())) {
                    withContext(Dispatchers.Main.immediate) {
                        if (media.canTakeOver()) attemptConnect(ProximityTrigger.MEDIA_ALREADY_PLAYING)
                    }
                }

                val keysChanged = state.magicKeys != previousState.magicKeys
                if (keysChanged) withContext(Dispatchers.Main.immediate) { updateScanKeys(device) }

                val batteryChanged = !state.battery.hasSameState(previousState.battery)
                if (batteryChanged) widgetRefresh.request()
                if (batteryChanged || state.controlStates != previousState.controlStates) {
                    withContext(Dispatchers.Main.immediate) {
                        refreshIsland(device, if (batteryChanged) IslandEvent.CONNECTION else IslandEvent.UPDATE)
                        if (batteryChanged) {
                            activeCard?.takeIf { it.owner === device }?.session?.updateBatteries(device.state.value.battery)
                        }
                    }
                }
                if (batteryChanged) updateDeviceNotification(device)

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

                    if (!settings.showIslandPopup) withContext(Dispatchers.Main.immediate) {
                        if (devices.value[device.macAddress] === device && !device.settings.value.showIslandPopup) {
                            connectionIsland.dismiss(device.macAddress)
                        }
                    }
                    if (settings.showBatteryHistory != previousSettings.showBatteryHistory ||
                        settings.batteryHistoryDays != previousSettings.batteryHistoryDays) widgetRefresh.request()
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
                    withContext(Dispatchers.Main.immediate) { refreshIsland(device, IslandEvent.UPDATE) }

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

    private fun refreshIsland(device: AppleDevice, event: IslandEvent = IslandEvent.CONNECTION) {
        val address = device.macAddress
        if (devices.value[address] !== device) return
        val session = device.aacp.sessionId
        if (!device.settings.value.showIslandPopup || device.connectionState.value != ConnectionState.CONNECTED) {
            connectionIsland.dismiss(address)
            return
        }
        connectionIsland.refresh(address, session, device.metadata.value, device.state.value, event) { id, value ->
            device.aacp.queueControl(id, byteArrayOf(value.toByte()), session) {
                devices.value[address] === device && device.settings.value.showIslandPopup && serviceCoroutineScope.isActive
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

    override fun onConfigurationChanged(newConfig: android.content.res.Configuration) {
        super.onConfigurationChanged(newConfig)
        updateWidgets()
    }

    private val widgetRefresh = WidgetUpdates()

    /** Launcher restores, explicit redraws and configuration changes bypass the previous frame. */
    fun updateWidgets() = widgetRefresh.request(force = true)

    private suspend fun renderWidgets() {
        val manager = AppWidgetManager.getInstance(this)
        val ids = manager.getAppWidgetIds(ComponentName(this, BatteryWidget::class.java))
        val controlIds = manager.getAppWidgetIds(ComponentName(this, NoiseControlWidget::class.java))
        if (ids.isEmpty() && controlIds.isEmpty()) return widgetRefresh.clear()
        val configs = widgetConfigRepository.configs().associateBy { it.appWidgetId }
        val targets = listeningTargets.value
        val material = BatteryWidget.materialEnabled(this)
        widgetRefresh.listening(controlIds, { id -> configs[id]?.let { targets[it.macAddress] } }) { id, target ->
            manager.updateAppWidget(id, NoiseControlWidget.views(this, id, target, material))
        }
        if (ids.isEmpty()) return widgetRefresh.clearBatteries()
        val candidates = devices.value.values.filterIsInstance<AppleDevice>().map {
            WidgetDevice(it.macAddress.value, it.connectionState.value == ConnectionState.CONNECTED, it.aacp.widgetReadings())
        }
        val phone = if (BillingManager.provider.isPremium.value && BatteryWidget.phoneEnabled(this))
            phoneReading(this) else null
        widgetRefresh.battery(ids, phone, { id ->
            candidates.widgetTarget(configs[id]?.macAddress?.value)?.readings.orEmpty()
        }) { group, readings ->
            manager.updateAppWidget(group, batteryViews(this, readings, phone, material))
        }
    }

    private data class PlaybackUpdate(
        val owner: AudioOwner,
        val link: Long,
        val report: PlaybackReport,
        val settings: AppleSettings,
        val phase: Int
    )

    // Audio events must not queue behind a Room cache write or a notification refresh.
    private fun CoroutineScope.observeAudio(device: AppleDevice) {
        launch(Dispatchers.Main.immediate) {
            var owner: AudioOwner? = null
            var lastHandoff: AudioOwnership? = null
            var presence = EarPresence.NONE
            var speech = 0
            var detecting = false
            val earbuds = device.metadata.map { AirPodsSpecs.getSpec(it.model).hasSeparateEarbuds }
                .distinctUntilChanged()
            combine(
                device.connectionState, device.connectionNumber, device.state.playbackReports(), device.settings, earbuds
            ) { connection, generation, report, settings, hasBuds ->
                if (connection != ConnectionState.CONNECTED || device.connectionState.value != connection ||
                    generation != device.connectionNumber.value) null
                else PlaybackUpdate(
                    device.audioOwner(), device.aacp.linkId, report, settings,
                    report.conversationPhase(hasBuds && settings.conversationAwarenessBothBudsOnly)
                )
            }.collect { update ->
                if (devices.value[device.macAddress] !== device) return@collect
                val current = update?.owner
                if (current != owner) {
                    if (owner != null) media.release(device.macAddress)
                    owner = current
                    lastHandoff = null
                    speech = 0
                    presence = EarPresence.NONE
                    detecting = false
                }
                if (update == null) return@collect

                val (_, link, report, settings, phase) = update
                val ownership = report.ownership
                if (ownership != device.state.value.ownership ||
                    ownership != null && ownership.session != update.owner.session) return@collect
                val loss = ownership?.lostAt
                if (loss != null && lastHandoff !== ownership) {
                    lastHandoff = ownership
                    media.handoff(update.owner, loss) {
                        val live = device.state.value
                        devices.value[device.macAddress] === device && device.audioOwner() == update.owner &&
                            live.ownership === ownership && !live.hasActiveCall()
                    }
                }
                // Keep monitoring profile policy and wear state. While another host
                // owns playback, speech and ear changes must not create new resumes.
                val local = loss == null
                val ears = settings.earDetectionEnabled && report.earDetection
                val next = report.presence
                if (!ears && detecting) media.stopEarDetection(update.owner)
                // If putting a bud back also enables speech pause, claim the pause before
                // insertion can resume. On removal, process the ear pause before restoring.
                val pauseFirst = phase != speech && ConversationLevel.speaking(phase) &&
                    settings.conversationAwarenessPauseMusicEnabled
                if (local && pauseFirst) media.conversation(update.owner, phase, settings)
                val afterRemoval = audioLinks.afterRemoval(
                    device.macAddress, link, ears, settings.disconnectWhenNotWearing, next != EarPresence.NONE
                )
                when (afterRemoval) {
                    AudioLinks.AfterRemoval.NO_CHANGE -> Unit
                    AudioLinks.AfterRemoval.CANCEL -> {
                        device.audioProfiles.cancelRemoval()
                        media.release(device.macAddress)
                    }
                    AudioLinks.AfterRemoval.RESTORE -> {
                        // A setting change can also end the temporary removal.
                        device.audioProfiles.restoreAfterRemoval { mayChangeWearAudio(device, link) }
                    }
                }
                if (ears && next != presence) {
                    processComponentStateChange(device, update.owner, link, presence, next, settings.disconnectWhenNotWearing, local)
                }
                detecting = ears
                presence = next

                if (local && phase != speech && !pauseFirst) media.conversation(update.owner, phase, settings)
                speech = phase
            }
        }
    }

    private fun mayChangeWearAudio(device: AppleDevice, link: Long): Boolean {
        val state = device.state.value
        return serviceCoroutineScope.isActive && devices.value[device.macAddress] === device &&
            device.aacp.linkId == link && state.owns && !state.hasActiveCall() && !media.callActive.value
    }

    private fun processComponentStateChange(
        device: AppleDevice,
        owner: AudioOwner,
        link: Long,
        old: EarPresence,
        new: EarPresence,
        disconnectWhenNotWearing: Boolean,
        localPlayback: Boolean
    ) {
        when {
            old == EarPresence.NONE -> {
                refreshIsland(device, IslandEvent.INSERTED)
                if (localPlayback) media.inserted(owner)
            }
            new == EarPresence.NONE -> {
                connectionIsland.removed(device.macAddress)
                if (localPlayback) media.removed(owner)
                if (disconnectWhenNotWearing && mayChangeWearAudio(device, link) &&
                    audioLinks.park(device.macAddress, link)) {
                    device.audioProfiles.parkForRemoval {
                        val settings = device.settings.value
                        settings.earDetectionEnabled && settings.disconnectWhenNotWearing &&
                            mayChangeWearAudio(device, link)
                    }
                }
            }
            localPlayback && new == EarPresence.FULL -> media.inserted(owner)
            localPlayback && old == EarPresence.FULL -> media.removed(owner)
        }
    }

    private fun CoroutineScope.observeHeartRate(device: AppleDevice) {
        val samples = device.state.map { it.currentHeartRate }.distinctUntilChanged()
        launch {
            samples.expireReadings(lastScreenOn, SystemClock::elapsedRealtime, device.aacp::expireHeartRate)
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
        if (checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
        val remaining = sample.remainingLiveMillis(SystemClock.elapsedRealtime())
        if (remaining == 0L) return
        val notification = NotificationCompat.Builder(this, "hrm_alert")
            .setSmallIcon(R.drawable.ic_pulse_alert)
            .setContentTitle(getString(R.string.high_heart_rate))
            .setContentText(getString(R.string.high_heart_rate_notification_text, sample.bpm))
            .setSubText(device.metadata.value.name)
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setVisibility(NotificationCompat.VISIBILITY_SECRET)
            .setOnlyAlertOnce(true)
            .setTimeoutAfter(remaining)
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
