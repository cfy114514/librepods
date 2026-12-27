package me.kavishdevar.librepods.presentation.overlays

import androidx.annotation.MainThread
import me.kavishdevar.librepods.core.bluetooth.MacAddress
import me.kavishdevar.librepods.core.bluetooth.aacp.types.ControlCommandIdentifier
import me.kavishdevar.librepods.core.devices.AppleMetadata
import me.kavishdevar.librepods.core.devices.AppleState
import me.kavishdevar.librepods.core.devices.listeningLevel
import me.kavishdevar.librepods.data.listeningTarget

/** One shared window. A dismissed or displaced announcement stays dismissed
 * for that connection, even while the other pair continues reporting. */
@MainThread
internal class ConnectionIsland(
    private val window: () -> IslandWindow,
    private val allowed: () -> Boolean,
    private val openApp: () -> Unit
) {
    private val shown = mutableMapOf<MacAddress, Long>()
    private var owner: MacAddress? = null

    fun dismiss(address: MacAddress) {
        if (owner != address) return
        owner = null
        window().close()
    }

    fun forget(address: MacAddress) {
        shown.remove(address)
        dismiss(address)
    }

    fun clear() {
        owner?.let(::dismiss)
        shown.clear()
    }

    fun refresh(
        address: MacAddress,
        session: Long,
        metadata: AppleMetadata,
        state: AppleState,
        allowOpen: Boolean,
        send: (ControlCommandIdentifier, Int) -> Unit
    ) {
        val announced = shown[address] == session
        if (!announced && owner == address) dismiss(address)
        if (announced && (owner != address || !window().isVisible)) return
        if (!announced && !allowOpen) return

        // Wait for the first earbud or headset report. An existing island must
        // clear its old level if only historical or case data remains.
        val level = state.battery.listeningLevel()
        if (!announced && (level == null || !allowed())) return
        val target = listeningTarget(address, session, metadata, state)
        val strength = state.controlStates[ControlCommandIdentifier.AUTO_ANC_STRENGTH]
            ?.firstOrNull()?.toInt()?.takeIf { it in 0..100 } ?: 50
        val popup = window()
        if (announced) {
            popup.updateAccessory(target, metadata.model, level, strength)
            return
        }

        popup.show(
            name = target.name, model = metadata.model, session = session,
            batteryLevel = level, openApp = openApp,
            supportsListening = target.modes.isNotEmpty(),
            supportsAdaptive = 4 in target.modes,
            showOffListeningMode = 1 in target.modes,
            noiseControlModeValue = target.current ?: 0,
            onNoiseControlModeChanged = { send(ControlCommandIdentifier.LISTENING_MODE, it) },
            adaptiveStrength = strength,
            onAdaptiveStrengthChanged = { send(ControlCommandIdentifier.AUTO_ANC_STRENGTH, it) }
        )
        owner = if (popup.isVisible) address else null
        if (popup.isVisible) shown[address] = session
    }
}
