package me.kavishdevar.librepods.presentation.screens.settings.proxcard

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import me.kavishdevar.librepods.LibrePodsApplication
import me.kavishdevar.librepods.core.devices.AirPodsModel
import me.kavishdevar.librepods.core.devices.AirPodsSpecs
import me.kavishdevar.librepods.core.devices.Battery
import me.kavishdevar.librepods.core.devices.BatteryComponent
import me.kavishdevar.librepods.core.devices.BatterySource
import me.kavishdevar.librepods.core.devices.BatteryStatus
import me.kavishdevar.librepods.presentation.navigation.LocalIsCurrentEntry
import me.kavishdevar.librepods.presentation.overlays.ProximityCardSession
import me.kavishdevar.librepods.presentation.overlays.ProximityCardWindow

internal class ProximityCardPreview(private val window: ProximityCardWindow) {
    private var session: ProximityCardSession? = null

    fun show() {
        session = window.show(
            name = spec.displayName,
            batteries = levels,
            spec = spec,
            onConnect = { session?.updateConnectionState(true) }
        )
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
internal fun rememberProximityCardPreview(): ProximityCardPreview {
    val window = (LocalContext.current.applicationContext as LibrePodsApplication).proximityCardWindow
    val preview = remember(window) { ProximityCardPreview(window) }
    if (LocalIsCurrentEntry.current) {
        DisposableEffect(preview) {
            preview.show()
            onDispose { preview.hide() }
        }
    }
    return preview
}
