package me.kavishdevar.librepods.presentation.screens.settings.island

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import me.kavishdevar.librepods.database.app.AppSettingsEntity
import me.kavishdevar.librepods.presentation.navigation.LocalIsCurrentEntry
import me.kavishdevar.librepods.presentation.overlays.IslandWindow
import me.kavishdevar.librepods.services.LibrePodsAccessibilityService

/** Use the same overlay implementation but never overwrite the service's current
 * device, control callbacks or pending timeout just to preview a style. */
@Composable
internal fun rememberIslandPreview(settings: AppSettingsEntity): IslandWindow {
    val service by LibrePodsAccessibilityService.instance.collectAsStateWithLifecycle()
    val context = service ?: LocalContext.current.applicationContext
    val preview = remember(context) { IslandWindow(context, settings) }
    if (LocalIsCurrentEntry.current) {
        LifecycleEventEffect(Lifecycle.Event.ON_PAUSE) { preview.close() }
        DisposableEffect(preview) {
            onDispose { preview.close() }
        }
    }
    return preview
}
