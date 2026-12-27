package me.kavishdevar.librepods.presentation.overlays

import android.content.Context
import androidx.annotation.MainThread
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import me.kavishdevar.librepods.database.app.AppSettingsEntity

/** Created on the service's main scope at the first eligible popup. */
internal class ServiceOverlays @MainThread constructor(
    mainScope: CoroutineScope,
    private val application: Context,
    private val accessibility: StateFlow<Context?>,
    private val settings: StateFlow<AppSettingsEntity>
) {
    private var islandWindow: IslandWindow? = null
    private var cardWindow: ProximityCardWindow? = null

    // Either window can be opened long after the other. Read both current values
    // on creation, without first attaching a window to the wrong context.
    val island: IslandWindow
        @MainThread get() = islandWindow ?: IslandWindow(accessibility.value ?: application, settings.value)
            .also { islandWindow = it }

    val card: ProximityCardWindow
        @MainThread get() = cardWindow ?: ProximityCardWindow(accessibility.value ?: application, settings.value)
            .also { cardWindow = it }

    init {
        mainScope.launch {
            try {
                launch {
                    accessibility.collect {
                        val context = it ?: application
                        islandWindow?.updateContext(context)
                        cardWindow?.updateContext(context)
                    }
                }
                settings.collect {
                    islandWindow?.updateSettings(it)
                    cardWindow?.updateSettings(it)
                }
            } finally {
                // A service can restart before a closing animation has even begun.
                islandWindow?.dispose()
                cardWindow?.dispose()
            }
        }
    }
}
