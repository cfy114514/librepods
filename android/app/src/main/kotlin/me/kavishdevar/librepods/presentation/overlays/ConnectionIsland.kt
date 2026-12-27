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
    enum class Event { CONNECTION, INSERTED, UPDATE }

    private val shown = mutableMapOf<MacAddress, Long>()
    private var owner: MacAddress? = null
    private var resting: MacAddress? = null

    fun removed(address: MacAddress) {
        if (owner != address) return
        val popup = window()
        if (!popup.keepCompactVisible) return
        val restore = popup.isVisible && popup.islandState != IslandState.CLOSE
        dismiss(address)
        if (restore) resting = address
    }

    fun dismiss(address: MacAddress) {
        if (resting == address) resting = null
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
        resting = null
        shown.clear()
    }

    fun refresh(
        address: MacAddress,
        session: Long,
        metadata: AppleMetadata,
        state: AppleState,
        event: Event,
        send: (ControlCommandIdentifier, Int) -> Unit
    ) {
        val announced = shown[address] == session
        if (!announced) dismiss(address)

        // Only automatic removal can be undone by insertion. Never replay the
        // expanded announcement or restore one hidden by a swipe, a settings
        // change, another pair or a different connection.
        val restore = announced && resting == address && event == Event.INSERTED
        if (restore) {
            resting = null
            if (!window().keepCompactVisible) return
        }
        val update = announced && !restore
        if (update && (owner != address || !window().isVisible)) return
        if (!announced && event == Event.UPDATE) return

        // Wait for the first earbud or headset report. An existing island must
        // clear its old level if only historical or case data remains.
        val level = state.battery.listeningLevel()
        if (!announced && level == null) return
        if (!update && !allowed()) return
        val target = listeningTarget(address, session, metadata, state)
        val strength = state.controlStates[ControlCommandIdentifier.AUTO_ANC_STRENGTH]
            ?.firstOrNull()?.toInt()?.takeIf { it in 0..100 } ?: 50
        val popup = window()
        if (update) {
            popup.updateAccessory(target, metadata.model, level, strength)
            return
        }

        resting = null
        popup.show(
            forcedState = if (restore) IslandState.COMPACT else null,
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
