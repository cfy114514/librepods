package me.kavishdevar.librepods.presentation.navigation

import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.absoluteOffset
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.AbsoluteAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.LayoutDirection
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation3.runtime.NavBackStack
import androidx.window.layout.FoldingFeature
import androidx.window.layout.WindowInfoTracker
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import me.kavishdevar.librepods.core.bluetooth.MacAddress
import me.kavishdevar.librepods.core.devices.Device

@Composable
private fun separatingFold(): FoldGap? {
    val activity = LocalActivity.current ?: return null
    val density = LocalDensity.current
    val features = remember(activity, density) {
        WindowInfoTracker.getOrCreate(activity).windowLayoutInfo(activity).map { info ->
            val fold = info.displayFeatures.filterIsInstance<FoldingFeature>().firstOrNull { it.isSeparating }
                ?: return@map null
            val bounds = fold.bounds
            with(density) {
                if (fold.orientation == FoldingFeature.Orientation.VERTICAL) {
                    FoldGap(true, bounds.left.toDp(), bounds.right.toDp())
                } else {
                    FoldGap(false, bounds.top.toDp(), bounds.bottom.toDp())
                }
            }
        }.catch { emit(null) }
    }
    val gap by features.collectAsStateWithLifecycle(initialValue = null)
    return gap
}

private fun Modifier.place(pane: PaneBounds) =
    absoluteOffset(pane.left, pane.top).size(pane.width, pane.height).clipToBounds()

internal fun List<Screen>.selectedSection(): Screen =
    asReversed().firstNotNullOfOrNull { page ->
        when (page) {
            is Screen.FindNearby -> Screen.DeviceList
            is DeviceScreen -> Screen.AppleScreen(page.macAddress)
            Screen.AppSettings -> Screen.AppSettings
            else -> null
        }
    } ?: Screen.DeviceList

/** A side-panel choice never opens a Bluetooth connection or retains the last device's editors. */
internal fun NavBackStack<Screen>.selectSection(
    origin: Screen,
    target: Screen,
    peer: ConnectedAccessory?,
    devices: Map<MacAddress, Device<*, *, *>>
) {
    if (firstOrNull() != Screen.DeviceList || lastOrNull() != origin || target == origin) return
    when (target) {
        is Screen.AppleScreen -> if (peer?.address != target.macAddress || !peer.currentIn(devices)) return
        Screen.DeviceList, Screen.AppSettings -> Unit
        else -> return
    }
    if (getOrNull(1) == target) {
        while (size > 2) removeAt(lastIndex)
    } else {
        while (size > 1) removeAt(lastIndex)
        if (target != Screen.DeviceList) add(target)
    }
}

/** Setup and public documents need an unobstructed pane without device navigation. */
@Composable
internal fun SinglePaneWindow(gap: FoldGap? = separatingFold(), content: @Composable () -> Unit) {
    // The hinge only changes the bounds, never the content. Keep setup in the
    // normal composition and measure it once in the physical pane.
    Box(
        Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surfaceContainer)
            .layout { measurable, constraints ->
                val width = constraints.maxWidth
                val height = constraints.maxHeight
                val pane = deviceWindow(width.toDp(), height.toDp(), allowNavigation = false, gap = gap).content
                val page = measurable.measure(Constraints.fixed(pane.width.roundToPx(), pane.height.roundToPx()))
                layout(width, height) { page.place(pane.left.roundToPx(), pane.top.roundToPx()) }
            }.clipToBounds()
    ) { content() }
}

@Composable
internal fun AdaptiveDeviceLayout(
    stack: NavBackStack<Screen>,
    devices: State<Map<MacAddress, Device<*, *, *>>>,
    connected: List<ConnectedAccessory>,
    gap: FoldGap? = separatingFold(),
    page: @Composable (splitPane: Boolean) -> Unit
) {
    val top = stack.last()
    val edits = remember(top) { UnsavedEdits() }
    val allowNavigation = stack.firstOrNull() == Screen.DeviceList
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val fontScale = LocalDensity.current.fontScale
    val select: (Screen, ConnectedAccessory?) -> Unit = { target, peer ->
        val navigate = { stack.selectSection(top, target, peer, devices.value) }
        if (target != top && edits.canLeave(navigate)) navigate()
    }

    BoxWithConstraints(
        modifier = Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surfaceContainerLow),
        contentAlignment = AbsoluteAlignment.TopLeft
    ) {
        val window = deviceWindow(maxWidth, maxHeight, allowNavigation, rtl, fontScale, gap)
        val navigation = window.navigation
        if (navigation != null) {
            val insets = if (window.tabletop) Modifier.consumeWindowInsets(WindowInsets.navigationBars) else Modifier
            Box(Modifier.place(navigation).then(insets)) {
                DeviceNavigationPanel(connected, stack.selectedSection(), window.tabletop, select)
            }
        }
        // Keep a single content slot and back stack across folds, resizing and orientation changes.
        val insets = if (window.tabletop) Modifier.consumeWindowInsets(WindowInsets.statusBars) else Modifier
        Box(Modifier.place(window.content).then(insets)) {
            CompositionLocalProvider(LocalEdits provides edits) { page(navigation != null) }
        }
    }
    DiscardChangesDialog(edits)
}
