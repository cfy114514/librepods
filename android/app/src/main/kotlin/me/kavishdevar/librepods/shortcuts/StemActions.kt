package me.kavishdevar.librepods.shortcuts

import me.kavishdevar.librepods.data.mediaHold
import me.kavishdevar.librepods.data.hasActiveCall
import me.kavishdevar.librepods.utils.AudioOwner
import me.kavishdevar.librepods.utils.MediaController
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import me.kavishdevar.librepods.billing.BillingManager
import me.kavishdevar.librepods.core.bluetooth.aacp.types.AppleEvent
import me.kavishdevar.librepods.core.bluetooth.aacp.types.ControlCommandIdentifier
import me.kavishdevar.librepods.core.data.StemAction
import me.kavishdevar.librepods.core.data.StemPressBud
import me.kavishdevar.librepods.core.data.StemPressType
import me.kavishdevar.librepods.core.devices.*
import me.kavishdevar.librepods.data.StemShortcutBinding
import me.kavishdevar.librepods.data.StemShortcutCodec
import me.kavishdevar.librepods.data.StemShortcutSide
import me.kavishdevar.librepods.data.effectiveStemSettings
import me.kavishdevar.librepods.data.listeningTarget
import me.kavishdevar.librepods.data.sideMask
import me.kavishdevar.librepods.services.LibrePodsAccessibilityService

internal suspend fun observeStems(
    device: AppleDevice,
    media: MediaController,
    phoneBusy: (Long) -> Boolean,
    current: () -> Boolean
) = coroutineScope {
    val premium = BillingManager.provider.isPremium
    fun binding(side: StemShortcutSide): StemShortcutBinding? {
        val left = side == StemShortcutSide.LEFT
        val settings = device.settings.value
        val action = if (left) settings.leftLongPressAction else settings.rightLongPressAction
        val target = if (left) settings.leftShortcut else settings.rightShortcut
        return when (action) {
            StemAction.CUSTOM_SHORTCUT -> StemShortcutBinding(side, action, StemShortcutCodec.decode(target))
            StemAction.DIGITAL_ASSISTANT -> StemShortcutBinding(side, action, null)
            else -> null
        }
    }

    val camera = LibrePodsAccessibilityService.cameraWindow
    launch {
        val requests = combine(device.settings, camera) { settings, window -> settings to window }
        combine(requests, device.connectionState, device.metadata, premium, device.connectionNumber) {
                (settings, window), state, metadata, paid, number ->
            if (state != ConnectionState.CONNECTED ||
                BaseCapability.STEM_CONFIG !in AirPodsSpecs.getSpec(metadata.model).baseCapabilities) null
            else {
                val press = if (metadata.model.supportsCameraRemote()) settings.cameraPress(window) else null
                number to settings.effectiveStemSettings(metadata.model).reporting(paid, press)
            }
        }.distinctUntilChanged().collectLatest { config ->
            if (config == null) return@collectLatest
            val (number, gestures) = config
            // A rejected write must not leave a bud in raw mode after leaving the camera.
            for (attempt in 0..2) {
                if (attempt != 0) delay(250L * attempt)
                if (!current() || device.connectionNumber.value != number ||
                    device.connectionState.value != ConnectionState.CONNECTED) return@collectLatest
                if (device.aacp.sendRawGesturesConfig(
                        singlePressCustomized = gestures.single, longPressCustomized = gestures.long
                    )) return@collectLatest
            }
        }
    }

    device.events.filterIsInstance<AppleEvent.StemPress>().collect { event ->
        fun connected() = current() && device.aacp.sessionId == event.session &&
            device.connectionState.value == ConnectionState.CONNECTED
        if (!connected()) return@collect
        val window = camera.value
        if (window != null && device.metadata.value.model.supportsCameraRemote() &&
            device.settings.value.cameraPress(window) == event.pressType) {
            launch {
                device.context.takePicture(window, event.receivedAt) {
                    connected() && device.metadata.value.model.supportsCameraRemote() &&
                        device.settings.value.cameraPress(window) == event.pressType
                }
            }
            return@collect
        }
        fun valid() = connected() && premium.value
        if (event.pressType != StemPressType.LONG_PRESS || !valid()) return@collect
        val side = if (event.bud == StemPressBud.LEFT) StemShortcutSide.LEFT else StemShortcutSide.RIGHT
        val action = device.settings.value.mediaHold(side)
        if (action != null) {
            if (event.duringCall) return@collect
            // No external activity or notification is involved in a media key. A rejected
            // media action must never fall through to an assistant or listening mode.
            withContext(Dispatchers.Main.immediate) {
                media.stem(AudioOwner(device.macAddress, event.session), action, event.receivedAt) {
                    valid() && !phoneBusy(event.receivedAt) && !device.state.value.hasActiveCall() &&
                        device.settings.value.effectiveStemSettings(device.metadata.value.model).mediaHold(side) == action &&
                        device.settings.value.cameraPress(camera.value) != StemPressType.LONG_PRESS
                }
            }
            return@collect
        }
        val selected = binding(side)
        if (selected == null) {
            // Raw reporting applies to both buds. Keep the unassigned side on the hardware list.
            val metadata = device.metadata.value
            val settings = device.settings.value.effectiveStemSettings(metadata.model)
            if (!settings.reporting(paid = true, camera = null).long) return@collect
            val state = device.state.value
            val target = listeningTarget(device.macAddress, event.session, metadata, state)
            if (target.current == null) return@collect
            val mask = settings.sideMask(side, target.modes)
                ?: state.controlStates[ControlCommandIdentifier.LISTENING_MODE_CONFIGS]?.firstOrNull()?.toInt()
                ?: return@collect
            val next = target.next(mask) ?: return@collect
            if (next != target.current) {
                device.aacp.selectListeningMode(next, event.session, target.current) {
                    valid() && device.metadata.value.model == metadata.model &&
                        device.settings.value.effectiveStemSettings(metadata.model) == settings && binding(side) == null
                }
            }
        } else withContext(Dispatchers.Main) {
            StemShortcutDispatcher.request(device.context, selected, event.receivedAt) {
                valid() && binding(side) == selected
            }
        }
    }
}
