package me.kavishdevar.librepods.presentation.screens.settings.proxcard

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import me.kavishdevar.librepods.core.devices.AirPodsModel
import me.kavishdevar.librepods.core.devices.AirPodsSpec
import me.kavishdevar.librepods.core.devices.AirPodsSpecs
import me.kavishdevar.librepods.core.devices.Battery
import me.kavishdevar.librepods.core.devices.BatteryComponent
import me.kavishdevar.librepods.core.devices.BatterySource
import me.kavishdevar.librepods.core.devices.BatteryStatus
import me.kavishdevar.librepods.database.app.AppSettingsEntity
import me.kavishdevar.librepods.presentation.navigation.LocalIsCurrentEntry
import me.kavishdevar.librepods.presentation.overlays.ProximityCardSession
import me.kavishdevar.librepods.presentation.overlays.ProximityCardState
import me.kavishdevar.librepods.presentation.overlays.ProximityCardWindow
import me.kavishdevar.librepods.services.LibrePodsAccessibilityService

internal class ProximityCardPreview(private val window: ProximityCardWindow) {
    private var session by mutableStateOf<ProximityCardSession?>(null)
    val showing get() = session?.state == ProximityCardState.VISIBLE
    val usingAccessibility get() = window.usingAccessibilityService

    fun show(): Boolean {
        session = window.show(
            name = spec.displayName,
            batteries = levels,
            spec = spec,
            onConnect = { session?.updateConnectionState(true) }
        )
        return showing
    }

    fun showFor(name: String, spec: AirPodsSpec, batteries: Set<Battery>, connected: Boolean): Boolean {
        session = window.show(name, batteries, spec, airPodsConnected = connected)
        return showing
    }

    fun updateDevice(batteries: Set<Battery>, connected: Boolean) {
        session?.updateBatteries(batteries)
        session?.updateConnectionState(connected)
    }

    fun hide() {
        session?.close()
        session = null
    }

    companion object {
        val spec = AirPodsSpecs.getSpec(AirPodsModel.AIRPODS_PRO_3)
        private val left = Battery(BatteryComponent.LEFT, 70, BatteryStatus.CHARGING, BatterySource.AACP, 0L)
        val levels = setOf(
            left,
            left.copy(component = BatteryComponent.RIGHT, level = 68, status = BatteryStatus.NOT_CHARGING),
            left.copy(component = BatteryComponent.CASE, level = 20, status = BatteryStatus.NOT_CHARGING)
        )
    }
}

@Composable
internal fun rememberProximityCardPreview(settings: AppSettingsEntity): ProximityCardPreview {
    val service by LibrePodsAccessibilityService.instance.collectAsStateWithLifecycle()
    val context = service ?: LocalContext.current.applicationContext
    val window = remember(context) { ProximityCardWindow(context, settings) }
    SideEffect { window.updateSettings(settings) }
    val preview = remember(window) { ProximityCardPreview(window) }
    if (LocalIsCurrentEntry.current) {
        LifecycleEventEffect(Lifecycle.Event.ON_PAUSE) { preview.hide() }
        DisposableEffect(preview) {
            onDispose { preview.hide() }
        }
    }
    return preview
}
