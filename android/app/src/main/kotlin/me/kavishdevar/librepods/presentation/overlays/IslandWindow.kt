/*
    LibrePods - AirPods liberated from Apple’s ecosystem
    Copyright (C) 2025 LibrePods contributors

    This program is free software: you can redistribute it and/or modify
    it under the terms of the GNU General Public License as published by
    the Free Software Foundation, either version 3 of the License, or
    any later version.

    This program is distributed in the hope that it will be useful,
    but WITHOUT ANY WARRANTY; without even the implied warranty of
    MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
    GNU General Public License for more details.

    You should have received a copy of the GNU General Public License
    along with this program.  If not, see <https://www.gnu.org/licenses/>.
*/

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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.unit.Density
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
import me.kavishdevar.librepods.core.devices.AirPodsModel
import me.kavishdevar.librepods.core.devices.AppleMetadata
import me.kavishdevar.librepods.data.app.Design
import me.kavishdevar.librepods.data.app.NightTheme
import me.kavishdevar.librepods.database.app.AppSettingsEntity
import me.kavishdevar.librepods.presentation.design.LibrePodsTheme
import me.kavishdevar.librepods.services.LibrePodsAccessibilityService
import kotlin.math.roundToInt

enum class IslandType {
    CONNECTED,
    TAKING_OVER,
    MOVED_TO_REMOTE,
    MOVED_TO_OTHER_DEVICE,
}

enum class IslandState {
    COMPACT,
    EXPANDED,
    CLOSE
}

@Suppress("unused")
class IslandWindow(
    private var context: Context,
    private var appSettings: AppSettingsEntity
) {
    private var windowManager: WindowManager = context.getSystemService(WindowManager::class.java)
    private var composeView: ComposeView? = null
    private var lifecycleOwner: IslandLifecycleOwner? = null

    private val handler = Handler(Looper.getMainLooper())
    private var pinned = false
    private var touching = false
    private var presentation by mutableLongStateOf(0L)
    private val autoClose = Runnable {
        if (!pinned && !touching && isVisible && islandState != IslandState.CLOSE) {
            if (appSettings.islandSettings.keepCompactVisible) changeState(IslandState.COMPACT)
            else close()
        }
    }

    private var currentAppSettings by mutableStateOf(appSettings)
    private var viewport by mutableStateOf(context.overlayViewport())

    private var name by mutableStateOf("AirPods Pro 3")
    private var model by mutableStateOf(AirPodsModel.AIRPODS_PRO_3)
    private var sourceSession by mutableLongStateOf(0L)
    private var type by mutableStateOf(IslandType.CONNECTED)
    private var batteryLevel by mutableIntStateOf(70)
    private var reversed by mutableStateOf(false)
    private var otherDeviceName by mutableStateOf(null as String?)

    private var supportsListening by mutableStateOf(true)
    private var supportsAdaptive by mutableStateOf(true)
    private var showOffListeningMode by mutableStateOf(false)
    private var noiseControlModeValue by mutableIntStateOf(4)
    private var adaptiveStrength by mutableIntStateOf(30)

    private var onNoiseControlModeChanged: (Int) -> Unit = { noiseControlModeValue = it }
    private var onAdaptiveStrengthChanged: (Int) -> Unit = { adaptiveStrength = it }

    private var openApp: () -> Unit = {}

    var usingAccessibilityService by mutableStateOf(false)
        private set

    init {
        usingAccessibilityService = context is LibrePodsAccessibilityService
    }

    var islandState by mutableStateOf(IslandState.CLOSE)
        private set

    val isVisible: Boolean
        get() = composeView?.parent != null && composeView?.visibility == View.VISIBLE

    fun updateContext(context: Context) {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            Handler(Looper.getMainLooper()).post { updateContext(context) }
            return
        }

        if (this.context === context) return
        val previous = islandState
        val reopen = composeView != null && previous != IslandState.CLOSE
        if (composeView != null) cleanupAndRemoveView(keepSession = reopen)
        this.context = context
        usingAccessibilityService = context is LibrePodsAccessibilityService
        windowManager = context.getSystemService(WindowManager::class.java)
        if (reopen) {
            islandState = previous
            attachWindow()
            scheduleTimeout()
        }
    }

    fun updateSettings(appSettings: AppSettingsEntity) {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            Handler(Looper.getMainLooper()).post { updateSettings(appSettings) }
            return
        }

        val before = this.appSettings.islandSettings
        val after = appSettings.islandSettings
        this.appSettings = appSettings
        this.currentAppSettings = appSettings
        if (before.keepCompactVisible != after.keepCompactVisible) scheduleTimeout()
        if (before.autoSizeExpanded != after.autoSizeExpanded || before.autoSizeCompact != after.autoSizeCompact ||
            before.expandedWidth != after.expandedWidth || before.expandedHeight != after.expandedHeight ||
            before.compactWidth != after.compactWidth || before.compactHeight != after.compactHeight ||
            before.offsetX != after.offsetX || before.offsetY != after.offsetY || before.fontSize != after.fontSize ||
            before.useMaterialStyle != after.useMaterialStyle || before.compactBatteryStyle != after.compactBatteryStyle ||
            before.showListeningModeControl != after.showListeningModeControl
        ) updateWindowParams(islandState)
    }

    fun updateAccessory(session: Long, metadata: AppleMetadata, modes: List<Int>) {
        if (sourceSession != session) return
        name = metadata.name
        model = metadata.model
        val resize = supportsListening != modes.isNotEmpty()
        supportsListening = modes.isNotEmpty()
        supportsAdaptive = 4 in modes
        showOffListeningMode = 1 in modes
        if (resize && islandState == IslandState.EXPANDED) updateWindowParams(islandState)
    }

    fun updateBattery(batteryPercentage: Int) {
        this.batteryLevel = batteryPercentage
    }

    fun updateNoiseControl(mode: Int, strength: Int, showOff: Boolean = showOffListeningMode) {
        this.noiseControlModeValue = mode
        this.adaptiveStrength = strength
        this.showOffListeningMode = showOff
    }

    fun changeState(state: IslandState) {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            Handler(Looper.getMainLooper()).post { changeState(state) }
            return
        }

        if (islandState == state) return
        islandState = state
        if (state != IslandState.CLOSE) updateWindowParams(state)
        scheduleTimeout()
    }

    fun show(
        name: String = this.name,
        batteryLevel: Int = this.batteryLevel,
        type: IslandType = IslandType.CONNECTED,
        reversed: Boolean = this.reversed,
        otherDeviceName: String? = this.otherDeviceName,
        onReverseAction: () -> Unit = {},

        openApp: () -> Unit = this.openApp,

        showOffListeningMode: Boolean = this.showOffListeningMode,
        noiseControlModeValue: Int = this.noiseControlModeValue,
        onNoiseControlModeChanged: (Int) -> Unit = {},
        adaptiveStrength: Int = this.adaptiveStrength,
        onAdaptiveStrengthChanged: (Int) -> Unit = {},

        forcedState: IslandState? = null,
        keepOpen: Boolean = false,
        supportsListening: Boolean = true,
        supportsAdaptive: Boolean = true,
        model: AirPodsModel = this.model,
        session: Long = 0L,
    ) {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            Handler(Looper.getMainLooper()).post {
                show(name, batteryLevel, type, reversed, otherDeviceName, onReverseAction,
                    openApp, showOffListeningMode, noiseControlModeValue, onNoiseControlModeChanged,
                    adaptiveStrength, onAdaptiveStrengthChanged, forcedState, keepOpen, supportsListening, supportsAdaptive, model, session)
            }
            return
        }

        Log.d("IslandWindow", "Showing island window: accessibility = $usingAccessibilityService")

        presentation++
        pinned = keepOpen
        touching = false
        this.batteryLevel = batteryLevel

        this.name = name
        this.model = model
        sourceSession = session
        this.type = type
        this.reversed = reversed
        this.otherDeviceName = otherDeviceName

        this.openApp = openApp

        this.supportsListening = supportsListening
        this.supportsAdaptive = supportsAdaptive
        this.showOffListeningMode = showOffListeningMode
        this.noiseControlModeValue = noiseControlModeValue
        this.adaptiveStrength = adaptiveStrength

        this.onNoiseControlModeChanged = {
            if (sourceSession == session && islandState != IslandState.CLOSE) {
                if (session == 0L) this.noiseControlModeValue = it
                onNoiseControlModeChanged(it)
            }
        }

        this.onAdaptiveStrengthChanged = {
            if (sourceSession == session && islandState != IslandState.CLOSE) {
                if (session == 0L) this.adaptiveStrength = it
                onAdaptiveStrengthChanged(it)
            }
        }

        islandState = forcedState ?: if (appSettings.islandSettings.enableExpanded) IslandState.EXPANDED else IslandState.COMPACT
        attachWindow()
        scheduleTimeout()
    }

    private fun attachWindow() {
        if (composeView == null) setupComposeView()
        if (composeView?.parent != null) {
            updateWindowParams(islandState)
            return
        }
        try {
            lifecycleOwner?.start()
            windowManager.addView(composeView, createLayoutParams())
            composeView?.visibility = View.VISIBLE
        } catch (e: Exception) {
            Log.e("IslandWindow", "Error adding overlay view", e)
            cleanupAndRemoveView()
        }
    }

    private fun updateWindowParams(state: IslandState) {
        if (composeView?.parent != null) {
            val params = createLayoutParams(state)
            try {
                windowManager.updateViewLayout(composeView, params)
            } catch (e: RuntimeException) {
                Log.w("IslandWindow", "Overlay unavailable", e)
                cleanupAndRemoveView()
            }
        }
    }

    private fun createLayoutParams(state: IslandState = islandState): WindowManager.LayoutParams {
        viewport = context.overlayViewport()
        val minimum = Density(context).islandMinimum(appSettings.islandSettings, supportsListening)
        val fitted = viewport.island(appSettings.islandSettings, state == IslandState.EXPANDED, minimum)
        val windowType = if (context is android.accessibilityservice.AccessibilityService) {
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY
        } else {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        }
        return WindowManager.LayoutParams(
            if (state == IslandState.EXPANDED) fitted.expandedWidth.roundToInt().coerceAtLeast(1)
            else WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            windowType,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_SPLIT_TOUCH or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSPARENT
        ).apply {
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            x = fitted.offsetX.roundToInt()
            y = fitted.offsetY.roundToInt()

            layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        }
    }

    private fun setupComposeView() {
        lifecycleOwner = IslandLifecycleOwner()

        composeView = ComposeView(context).apply {
            val ownerView = this
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)

            setViewTreeLifecycleOwner(lifecycleOwner)
            setViewTreeSavedStateRegistryOwner(lifecycleOwner)
            setViewTreeViewModelStoreOwner(lifecycleOwner)

            setContent {
                ObserveOverlayViewport(viewport) {
                    if (composeView === ownerView) updateWindowParams(islandState)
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
                    // A drag that began on another pair must not follow the new callbacks.
                    val id = presentation
                    fun current() = composeView === ownerView && presentation == id
                    key(id) {
                        IslandContent(
                            name = name,
                            model = model,
                            type = type,
                            batteryLevel = batteryLevel,
                            reversed = reversed,
                            otherDeviceName = otherDeviceName,

                            islandSettings = viewport.island(
                                currentAppSettings.islandSettings, islandState == IslandState.EXPANDED,
                                LocalDensity.current.islandMinimum(currentAppSettings.islandSettings, supportsListening)
                            ),
                            maxHeightPx = viewport.islandHeightLimit(
                                currentAppSettings.islandSettings.autoSize(islandState == IslandState.EXPANDED)
                            ),
                            cutoutTopPx = viewport.cutoutTop,
                            islandState = islandState,

                            openApp = { if (current() && islandState != IslandState.CLOSE) openApp() },
                            changeState = { state ->
                                if (current() && islandState != IslandState.CLOSE) changeState(state)
                            },
                            onClosed = { if (current() && islandState == IslandState.CLOSE) cleanupAndRemoveView() },
                            onTouch = { down ->
                                if (current()) {
                                    touching = down
                                    scheduleTimeout()
                                }
                            },

                            supportsListening = supportsListening,
                            supportsAdaptive = supportsAdaptive,
                            showOffListeningMode = showOffListeningMode,
                            noiseControlModeValue = noiseControlModeValue,
                            onNoiseControlModeChanged = this@IslandWindow.onNoiseControlModeChanged,
                            adaptiveStrength = this@IslandWindow.adaptiveStrength,
                            onAdaptiveStrengthChanged = this@IslandWindow.onAdaptiveStrengthChanged
                        )
                    }
                }
            }
        }
    }

    private fun scheduleTimeout() {
        handler.removeCallbacks(autoClose)
        if (pinned || touching || !isVisible || islandState == IslandState.CLOSE ||
            (islandState == IslandState.COMPACT && appSettings.islandSettings.keepCompactVisible)
        ) return
        handler.postDelayed(autoClose, 4_500L)
    }

    fun close() {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            Handler(Looper.getMainLooper()).post { close() }
            return
        }

        changeState(IslandState.CLOSE)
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
            Log.e("IslandWindow", "Error removing view: $e")
        } finally {
            composeView = null
            lifecycleOwner?.stop()
            lifecycleOwner = null
            handler.removeCallbacks(autoClose)
            touching = false
            if (!keepSession) {
                sourceSession = 0L
                openApp = {}
                onNoiseControlModeChanged = {}
                onAdaptiveStrengthChanged = {}
            }
            islandState = IslandState.CLOSE
        }
    }
}

private class IslandLifecycleOwner: LifecycleOwner, ViewModelStoreOwner, SavedStateRegistryOwner {
    private val savedStateRegistryController = SavedStateRegistryController.create(this)
    private val store = ViewModelStore()

    override val lifecycle: Lifecycle
        field = LifecycleRegistry(this)
    override val savedStateRegistry: SavedStateRegistry get() = savedStateRegistryController.savedStateRegistry
    override val viewModelStore: ViewModelStore get() = store

    fun start() {
        savedStateRegistryController.performRestore(null)
        lifecycle.handleLifecycleEvent(Lifecycle.Event.ON_CREATE)
        lifecycle.handleLifecycleEvent(Lifecycle.Event.ON_START)
        lifecycle.handleLifecycleEvent(Lifecycle.Event.ON_RESUME)
    }

    fun stop() {
        lifecycle.handleLifecycleEvent(Lifecycle.Event.ON_PAUSE)
        lifecycle.handleLifecycleEvent(Lifecycle.Event.ON_STOP)
        lifecycle.handleLifecycleEvent(Lifecycle.Event.ON_DESTROY)
        store.clear()
    }
}
