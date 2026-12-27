package me.kavishdevar.librepods.shortcuts

import android.os.SystemClock
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import me.kavishdevar.librepods.billing.BillingManager
import me.kavishdevar.librepods.core.bluetooth.aacp.types.AppleEvent
import me.kavishdevar.librepods.core.bluetooth.aacp.types.ControlCommandIdentifier
import me.kavishdevar.librepods.core.data.StemAction
import me.kavishdevar.librepods.core.data.StemPressBud
import me.kavishdevar.librepods.core.devices.*
import me.kavishdevar.librepods.data.StemShortcutSide
import me.kavishdevar.librepods.data.effectiveStemSettings
import me.kavishdevar.librepods.data.hasActiveCall
import me.kavishdevar.librepods.data.isMediaControl
import me.kavishdevar.librepods.data.listeningTarget
import me.kavishdevar.librepods.data.holdCycle
import me.kavishdevar.librepods.services.LibrePodsAccessibilityService
import me.kavishdevar.librepods.utils.AudioOwner
import me.kavishdevar.librepods.utils.MediaController

internal suspend fun observeGestureReporting(
    device: AppleDevice,
    premium: StateFlow<Boolean>,
    camera: StateFlow<CameraWindow?>,
    callActive: StateFlow<Boolean>,
    current: () -> Boolean
) {
    val calls = combine(callActive, device.state.map { it.hasActiveCall() }.distinctUntilChanged()) {
            local, remote -> local || remote
    }.distinctUntilChanged()
    val requests = combine(device.settings, camera, calls) { settings, window, busy -> Triple(settings, window, busy) }
    combine(requests, device.aacp.respondingSession, device.metadata, premium) {
            (settings, window, busy), session, metadata, paid ->
        if (session == null || device.aacp.sessionId != session) null
        else settings.requestedGestures(metadata.model, paid, window, busy)?.let { session to it }
    }.distinctUntilChanged().collectLatest { config ->
        if (config == null) return@collectLatest
        val (session, gestures) = config
        // A retry must neither target a new socket nor undo an intervening call or camera change.
        for (attempt in 0..2) {
            if (attempt != 0) delay(250L * attempt)
            if (!current() || device.aacp.sessionId != session ||
                device.connectionState.value != ConnectionState.CONNECTED) return@collectLatest
            val sent = device.aacp.sendRawGesturesConfig(gestures, session) {
                current() && gestures == device.settings.value.requestedGestures(
                    device.metadata.value.model, premium.value, camera.value,
                    callActive.value || device.state.value.hasActiveCall()
                )
            }
            if (sent) return@collectLatest
        }
    }
}

internal suspend fun observeStems(
    device: AppleDevice,
    media: MediaController,
    current: () -> Boolean
) = coroutineScope {
    val premium = BillingManager.provider.isPremium
    val camera = LibrePodsAccessibilityService.cameraWindow
    launch { observeGestureReporting(device, premium, camera, media.callActive, current) }

    device.events.filterIsInstance<AppleEvent.StemPress>().collect { event ->
        fun connected() = current() && device.aacp.sessionId == event.session &&
            device.connectionState.value == ConnectionState.CONNECTED && !event.duringCall &&
            !media.callBlocked(event.receivedAt) && !device.state.value.hasActiveCall()
        if (!connected() || SystemClock.elapsedRealtime() - event.receivedAt !in 0L..1_000L) return@collect
        val press = event.pressType
        val window = camera.value
        if (window != null && device.metadata.value.model.supportsCameraRemote() &&
            device.settings.value.cameraPress(window) == press) {
            launch {
                device.context.takePicture(window, event.receivedAt) {
                    connected() && device.metadata.value.model.supportsCameraRemote() &&
                        device.settings.value.cameraPress(window) == press
                }
            }
            return@collect
        }
        fun valid() = connected() && premium.value && device.settings.value.cameraPress(camera.value) != press
        if (!valid()) return@collect
        val side = if (event.bud == StemPressBud.LEFT) StemShortcutSide.LEFT else StemShortcutSide.RIGHT
        fun settingsNow() = device.settings.value.effectiveStemSettings(device.metadata.value.model)
        val settings = settingsNow()
        val action = settings.forwardedAction(side, press) ?: return@collect
        if (action.isMediaControl()) {
            withContext(Dispatchers.Main.immediate) {
                media.stem(AudioOwner(device.macAddress, event.session), action, event.receivedAt) {
                    valid() && settingsNow().forwardedAction(side, press) == action
                }
            }
        } else if (action == StemAction.CYCLE_listening_mode_MODES) {
            val metadata = device.metadata.value
            val state = device.state.value
            val target = listeningTarget(device.macAddress, event.session, metadata, state)
            if (target.current == null) return@collect
            val id = ControlCommandIdentifier.LISTENING_MODE_CONFIGS
            val mask = settings.holdCycle(side, target.modes, state.controlStates[id]) ?: return@collect
            val next = target.next(mask) ?: return@collect
            if (next != target.current) {
                device.aacp.selectListeningMode(next, event.session, target.current) {
                    val liveState = device.state.value
                    val live = listeningTarget(device.macAddress, event.session, metadata, liveState)
                    valid() && device.metadata.value.model == metadata.model && settingsNow() == settings &&
                        live.modes == target.modes && settings.holdCycle(side, live.modes, liveState.controlStates[id]) == mask &&
                        SystemClock.elapsedRealtime() - event.receivedAt in 0L..1_000L
                }
            }
        } else {
            val selected = settings.shortcutBinding(side, press) ?: return@collect
            withContext(Dispatchers.Main) {
                StemShortcutDispatcher.request(device.context, selected, event.receivedAt) {
                    valid() && settingsNow().shortcutBinding(side, press) == selected
                }
            }
        }
    }
}
