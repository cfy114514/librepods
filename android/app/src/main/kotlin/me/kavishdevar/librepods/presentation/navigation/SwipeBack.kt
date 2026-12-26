package me.kavishdevar.librepods.presentation.navigation

import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.rememberLifecycleOwner
import androidx.navigation3.runtime.NavBackStack
import androidx.navigation3.runtime.NavEntry
import androidx.navigation3.runtime.rememberDecoratedNavEntries
import androidx.navigation3.runtime.rememberSaveableStateHolderNavEntryDecorator
import kotlin.coroutines.cancellation.CancellationException
import kotlin.math.abs

private class LastDestination(var screen: Screen? = null)

@Composable
internal fun ScreenNavDisplay(
    backStack: NavBackStack<Screen>,
    swipeEnabled: Boolean,
    page: @Composable (Screen, (() -> Unit)?) -> Unit
) {
    val top = backStack.last()
    val entries = rememberDecoratedNavEntries(
        backStack = backStack,
        entryDecorators = listOf(rememberSaveableStateHolderNavEntryDecorator()),
        entryProvider = { screen ->
            NavEntry(screen) { page(screen, LocalNavigateBack.current) }
        }
    )
    val last = remember { LastDestination() }
    val paneWidth = remember { mutableIntStateOf(0) }
    val edits = rememberUpdatedState(LocalEdits.current)
    val hasParent = entries.size > 1

    // Key the motion owner, not the whole pane. An interrupted animation cannot finish on
    // a sibling's page. Each NavEntry retains one saveable slot as it moves to or from preview.
    val motion = key(top) {
        val scope = rememberCoroutineScope()
        remember {
            val entering = hasParent && backStack[backStack.lastIndex - 1] == last.screen
            val dismiss: () -> Unit = {
                if (backStack.size > 1 && backStack.last() == top) backStack.removeAt(backStack.lastIndex)
            }
            PaneMotion(scope, paneWidth, entering, dismiss) {
                backStack.lastOrNull() == top && edits.value?.canLeave(dismiss) != false
            }
        }
    }
    SideEffect { last.screen = top }
    LaunchedEffect(motion) { motion.enter() }
    PredictiveBackHandler(enabled = hasParent) { events ->
        motion.startPredictive()
        try {
            events.collect { motion.predict(it.progress) }
            motion.finishPredictive(true)
        } catch (_: CancellationException) {
            motion.finishPredictive(false)
        }
    }

    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val direction = if (rtl) -1f else 1f
    val flingThreshold = with(LocalDensity.current) { 1000.dp.toPx() }
    val navigateBack = remember(motion, hasParent) { if (hasParent) motion::requestBack else null }

    SharedTransitionLayout {
        CompositionLocalProvider(LocalSharedTransitionScope provides this, LocalPaneMotion provides motion) {
            Box(Modifier.fillMaxSize().clipToBounds().onSizeChanged { paneWidth.intValue = it.width }) {
                val current = entries.lastIndex
                val start = if (hasParent && motion.moving) current - 1 else current
                for (index in start..current) {
                    val entry = entries[index]
                    key(entry.contentKey) {
                        val active = index == current
                        val lifecycle = if (active) LocalLifecycleOwner.current
                            else rememberLifecycleOwner(Lifecycle.State.STARTED)
                        val motionLayer = if (active) {
                            Modifier.draggable(
                                enabled = swipeEnabled && hasParent,
                                state = rememberDraggableState { motion.dragBy(it) },
                                orientation = Orientation.Horizontal,
                                reverseDirection = rtl,
                                onDragStarted = { motion.startDrag() },
                                onDragStopped = { motion.stopDrag(it, flingThreshold) }
                            ).graphicsLayer { translationX = direction * size.width * abs(motion.progress) }
                        } else {
                            Modifier.previewOnly().graphicsLayer {
                                translationX = -direction * size.width / 3f * (1f - abs(motion.progress))
                            }
                        }
                        CompositionLocalProvider(
                            LocalLifecycleOwner provides lifecycle,
                            LocalIsCurrentEntry provides active,
                            LocalNavigateBack provides if (active) navigateBack else null
                        ) {
                            Box(Modifier.fillMaxSize().then(motionLayer)) { entry.Content() }
                        }
                    }
                }
            }
        }
    }
}

private fun Modifier.previewOnly() = clearAndSetSemantics { }.pointerInput(Unit) {
    awaitPointerEventScope {
        while (true) awaitPointerEvent(PointerEventPass.Initial).changes.forEach { it.consume() }
    }
}
