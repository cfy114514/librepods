package me.kavishdevar.librepods.shortcuts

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

internal suspend fun observeStems(device: AppleDevice, current: () -> Boolean) = coroutineScope {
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

    launch {
        combine(device.settings, device.connectionState, device.metadata, premium, device.connectionNumber) {
                settings, state, metadata, paid, number ->
            if (state != ConnectionState.CONNECTED ||
                BaseCapability.STEM_CONFIG !in AirPodsSpecs.getSpec(metadata.model).baseCapabilities) null
            else number to (paid && (settings.leftLongPressAction != StemAction.CYCLE_listening_mode_MODES ||
                settings.rightLongPressAction != StemAction.CYCLE_listening_mode_MODES))
        }.distinctUntilChanged().collect { config ->
            if (config != null && current()) {
                device.setControlCommand(ControlCommandIdentifier.RAW_GESTURES_CONFIG, if (config.second) 8 else 0)
            }
        }
    }

    device.events.filterIsInstance<AppleEvent.StemPress>().collect { event ->
        fun valid() = current() && device.aacp.sessionId == event.session &&
            device.connectionState.value == ConnectionState.CONNECTED && premium.value
        if (event.pressType != StemPressType.LONG_PRESS || !valid()) return@collect
        val side = if (event.bud == StemPressBud.LEFT) StemShortcutSide.LEFT else StemShortcutSide.RIGHT
        val selected = binding(side)
        if (selected == null) {
            // Raw reporting applies to both buds. Preserve normal cycling on the unassigned side.
            if (StemShortcutSide.entries.none { binding(it) != null }) return@collect
            val controls = device.state.value.controlStates
            val mask = controls[ControlCommandIdentifier.LISTENING_MODE_CONFIGS]?.firstOrNull()?.toInt() ?: return@collect
            val mode = controls[ControlCommandIdentifier.LISTENING_MODE]?.firstOrNull()?.toInt() ?: return@collect
            val modes = listOf(1, 3, 4, 2).filter { mask and (1 shl (it - 1)) != 0 }
            if (modes.isNotEmpty() && valid()) {
                device.setControlCommand(ControlCommandIdentifier.LISTENING_MODE, modes[(modes.indexOf(mode) + 1) % modes.size])
            }
        } else withContext(Dispatchers.Main) {
            StemShortcutDispatcher.request(device.context, selected, event.receivedAt) {
                valid() && binding(side) == selected
            }
        }
    }
}
