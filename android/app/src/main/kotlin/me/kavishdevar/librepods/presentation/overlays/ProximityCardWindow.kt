package me.kavishdevar.librepods.presentation.overlays

import android.content.Context
import android.graphics.PixelFormat
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import androidx.annotation.MainThread
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.heightIn
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.lifecycle.setViewTreeViewModelStoreOwner
import androidx.savedstate.SavedStateRegistry
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import me.kavishdevar.librepods.core.devices.AirPodsSpec
import me.kavishdevar.librepods.core.devices.Battery
import me.kavishdevar.librepods.data.app.Design
import me.kavishdevar.librepods.data.app.NightTheme
import me.kavishdevar.librepods.database.app.AppSettingsEntity
import me.kavishdevar.librepods.presentation.design.LibrePodsTheme
import me.kavishdevar.librepods.services.LibrePodsAccessibilityService
import kotlin.math.roundToInt

enum class ProximityCardState {
    VISIBLE,
    CLOSED
}

/** A caller can only update or close the card it opened, even if the next pair
 * has the same name and model. A preview never inherits a connection action. */
internal class ProximityCardSession(
    val name: String,
    val spec: AirPodsSpec,
    batteries: Set<Battery>,
    connected: Boolean,
    onConnect: () -> Unit
) {
    var state by mutableStateOf(ProximityCardState.VISIBLE)
        private set
    var batteries by mutableStateOf(batteries)
        private set
    var connected by mutableStateOf(connected)
        private set
    private var connectAction: (() -> Unit)? = onConnect

    fun updateBatteries(value: Set<Battery>) {
        if (state == ProximityCardState.VISIBLE) batteries = value
    }

    fun updateConnectionState(value: Boolean) {
        if (state == ProximityCardState.VISIBLE) connected = value
    }

    fun connect() {
        if (!connected) connectAction?.invoke()
    }

    fun close() {
        state = ProximityCardState.CLOSED
        connectAction = null
    }
}

class ProximityCardWindow(
    private var context: Context,
    appSettings: AppSettingsEntity
) {
    private var windowManager: WindowManager = context.getSystemService(WindowManager::class.java)
    private var composeView: ComposeView? = null
    private var lifecycleOwner: ProxCardLifecycleOwner? = null

    private var currentAppSettings by mutableStateOf(appSettings)
    private var viewport by mutableStateOf(context.overlayViewport())
    private var current by mutableStateOf<ProximityCardSession?>(null)

    var usingAccessibilityService by mutableStateOf(context is LibrePodsAccessibilityService)
        private set

    fun updateContext(context: Context) {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            Handler(Looper.getMainLooper()).post { updateContext(context) }
            return
        }

        if (this.context === context) return
        val reopen = current?.takeIf { it.state == ProximityCardState.VISIBLE }
        if (composeView != null) cleanupAndRemoveView(keepSession = reopen != null)
        this.context = context
        usingAccessibilityService = context is LibrePodsAccessibilityService
        windowManager = context.getSystemService(WindowManager::class.java)
        if (reopen != null) attachWindow()
    }

    fun updateSettings(appSettings: AppSettingsEntity) {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            Handler(Looper.getMainLooper()).post { updateSettings(appSettings) }
            return
        }

        val before = currentAppSettings.proximityCardSettings
        currentAppSettings = appSettings
        val after = appSettings.proximityCardSettings
        if (before.width != after.width || before.height != after.height || before.offsetY != after.offsetY ||
            before.centerOnTablet != after.centerOnTablet || before.useMaterialStyle != after.useMaterialStyle
        ) updateWindowParams()
    }

    @MainThread
    internal fun show(
        name: String,
        batteries: Set<Battery>,
        spec: AirPodsSpec,
        onConnect: () -> Unit = {},
        airPodsConnected: Boolean = false
    ): ProximityCardSession {
        val next = ProximityCardSession(name, spec, batteries, airPodsConnected, onConnect)
        current?.close()
        current = next
        attachWindow()
        return next
    }

    private fun attachWindow() {
        try {
            if (composeView == null) setupComposeView()
            if (composeView?.parent != null) {
                updateWindowParams()
                return
            }
            lifecycleOwner?.start()
            windowManager.addView(composeView, createLayoutParams())
            composeView?.visibility = View.VISIBLE
        } catch (e: Exception) {
            Log.e("ProximityCardWindow", "Error adding overlay view", e)
            cleanupAndRemoveView()
        }
    }

    private fun updateWindowParams() {
        if (composeView?.parent != null) {
            try {
                windowManager.updateViewLayout(composeView, createLayoutParams())
            } catch (e: RuntimeException) {
                Log.w("ProximityCardWindow", "Overlay unavailable", e)
                cleanupAndRemoveView()
            }
        }
    }

    private fun createLayoutParams(): WindowManager.LayoutParams {
        val windowType = if (context is android.accessibilityservice.AccessibilityService) {
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY
        } else {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        }

        viewport = context.overlayViewport()
        val cardSettings = viewport.card(currentAppSettings.proximityCardSettings)

        val isTabletDevice = context.resources.configuration.centerCard(cardSettings)

        return WindowManager.LayoutParams(
            cardSettings.width.toInt(),
            if (cardSettings.useMaterialStyle) WindowManager.LayoutParams.WRAP_CONTENT else cardSettings.height.toInt(),
            windowType,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_SPLIT_TOUCH or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSPARENT
        ).apply {
            gravity = if (isTabletDevice) {
                Gravity.CENTER
            } else {
                Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
            }

            x = 0
            y = if (isTabletDevice) 0 else cardSettings.offsetY.roundToInt()

            layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        }
    }

    private fun setupComposeView() {
        lifecycleOwner = ProxCardLifecycleOwner()

        composeView = ComposeView(context).apply {
            val ownerView = this
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)

            setViewTreeLifecycleOwner(lifecycleOwner)
            setViewTreeSavedStateRegistryOwner(lifecycleOwner)
            setViewTreeViewModelStoreOwner(lifecycleOwner)

            setContent {
                ObserveOverlayViewport(viewport) {
                    if (composeView === ownerView) updateWindowParams()
                }
                val darkTheme = when (currentAppSettings.nightMode) {
                    NightTheme.Dark -> true
                    NightTheme.Light -> false
                    NightTheme.System -> isSystemInDarkTheme()
                }

                LibrePodsTheme(
                    design = Design(
                        system = currentAppSettings.designSystem,
                        colorStyle = currentAppSettings.colorStyle,
                        overrideMaterialColor = currentAppSettings.overrideMaterialColor,
                        contrastLevel = currentAppSettings.contrastLevel,
                        iconStyle = currentAppSettings.iconStyle
                    ),
                    accessibilitySettings = currentAppSettings.accessibilitySettings,
                    fontSettings = currentAppSettings.fontSettings,
                    darkTheme = darkTheme
                ) {
                    val card = viewport.card(currentAppSettings.proximityCardSettings)
                    // WRAP_CONTENT plus FLAG_LAYOUT_NO_LIMITS can otherwise put a tall card offscreen.
                    val available = with(LocalDensity.current) {
                        (viewport.height - if (context.resources.configuration.centerCard(card)) 0f else card.offsetY).toDp()
                    }
                    val session = current ?: return@LibrePodsTheme
                    key(session) {
                        ProximityCardContent(
                            name = session.name,
                            batteries = session.batteries,
                            settings = card,
                            modifier = Modifier.heightIn(max = available),
                            spec = session.spec,
                            cardState = session.state,
                            onConnect = session::connect,
                            onClosed = {
                                if (composeView === ownerView && current === session) cleanupAndRemoveView()
                            },
                            airPodsConnected = session.connected,
                            onDismissRequest = session::close
                        )
                    }
                }
            }
        }
    }

    @MainThread
    internal fun dispose() = cleanupAndRemoveView()

    private fun cleanupAndRemoveView(keepSession: Boolean = false) {
        try {
            composeView?.let { view ->
                if (view.parent != null) {
                    windowManager.removeView(view)
                }
            }
        } catch (e: Exception) {
            Log.e("ProximityCardWindow", "Error removing view: $e")
        } finally {
            composeView = null
            if (!keepSession) {
                current?.close()
                current = null
            }
            val owner = lifecycleOwner
            lifecycleOwner = null
            owner?.stop()
        }
    }
}

private class ProxCardLifecycleOwner: LifecycleOwner, ViewModelStoreOwner, SavedStateRegistryOwner {
    private val savedStateRegistryController = SavedStateRegistryController.create(this)
    private val store = ViewModelStore()

    override val lifecycle: Lifecycle
        field = LifecycleRegistry(this)

    override val savedStateRegistry: SavedStateRegistry
        get() = savedStateRegistryController.savedStateRegistry

    override val viewModelStore: ViewModelStore
        get() = store

    fun start() {
        savedStateRegistryController.performRestore(null)
        lifecycle.handleLifecycleEvent(Lifecycle.Event.ON_CREATE)
        lifecycle.handleLifecycleEvent(Lifecycle.Event.ON_START)
        lifecycle.handleLifecycleEvent(Lifecycle.Event.ON_RESUME)
    }

    fun stop() {
        // ComposeView can fail during construction, before ON_CREATE. Never
        // synthesize a lifecycle for a window that did not reach that point.
        try {
            if (lifecycle.currentState.isAtLeast(Lifecycle.State.CREATED)) {
                lifecycle.handleLifecycleEvent(Lifecycle.Event.ON_DESTROY)
            }
        } finally {
            store.clear()
        }
    }
}
