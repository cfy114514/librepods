package me.kavishdevar.librepods.presentation.navigation

import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.animation.togetherWith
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
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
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
import androidx.navigation3.runtime.NavBackStack
import androidx.navigation3.runtime.NavEntry
import androidx.navigation3.scene.Scene
import androidx.navigation3.scene.SceneStrategy
import androidx.navigation3.scene.SceneStrategyScope
import androidx.navigation3.ui.NavDisplay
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
    // Navigation3 also calculates scenes for back previews. Only a committed top is history.
    val last = remember { LastDestination() }
    val entering = remember(top) { backStack.size > 1 && backStack[backStack.lastIndex - 1] == last.screen }
    SideEffect { last.screen = top }

    val dismiss = remember(backStack) {
        { expected: Any ->
            if (backStack.size > 1 && backStack.last().toString() == expected) {
                backStack.removeAt(backStack.lastIndex)
            }
        }
    }
    val strategy = remember(swipeEnabled, entering, dismiss) {
        SwipeBackSceneStrategy(swipeEnabled, entering, dismiss)
    }

    SharedTransitionLayout {
        CompositionLocalProvider(LocalSharedTransitionScope provides this) {
            NavDisplay(
                sharedTransitionScope = this,
                backStack = backStack,
                sceneStrategies = listOf(strategy),
                onBack = { dismiss(top.toString()) },
                entryProvider = { screen ->
                    NavEntry(screen, contentKey = screen.toString()) {
                        page(screen, LocalNavigateBack.current)
                    }
                },
                transitionSpec = { EnterTransition.None togetherWith ExitTransition.None },
                popTransitionSpec = { EnterTransition.None togetherWith ExitTransition.None },
                predictivePopTransitionSpec = { EnterTransition.None togetherWith ExitTransition.None }
            )
        }
    }
}

private class SwipeBackSceneStrategy(
    private val enabled: Boolean,
    private val entering: Boolean,
    private val onDismiss: (Any) -> Unit
) : SceneStrategy<Screen> {
    override fun SceneStrategyScope<Screen>.calculateScene(
        entries: List<NavEntry<Screen>>
    ): Scene<Screen>? {
        val current = entries.lastOrNull() ?: return null
        val parent = entries.getOrNull(entries.lastIndex - 1)
        val history = entries.dropLast(1)
        return object : Scene<Screen> {
            override val key = current.contentKey
            override val entries = listOfNotNull(parent, current)
            override val previousEntries = history
            override val content: @Composable () -> Unit = {
                key(current.contentKey) {
                    SwipeBackPane(parent, current, enabled, entering) { onDismiss(current.contentKey) }
                }
            }
        }
    }
}

@Composable
private fun SwipeBackPane(
    parent: NavEntry<Screen>?,
    current: NavEntry<Screen>,
    swipeEnabled: Boolean,
    entering: Boolean,
    onDismiss: () -> Unit
) {
    val scope = rememberCoroutineScope()
    val motion = remember { PaneMotion(scope, entering && parent != null, onDismiss) }
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val direction = if (rtl) -1f else 1f
    val flingThreshold = with(LocalDensity.current) { 1000.dp.toPx() }
    val navigateBack = remember(motion, parent != null) { if (parent == null) null else motion::requestBack }

    LaunchedEffect(motion) { motion.enter() }

    PredictiveBackHandler(enabled = parent != null) { events ->
        motion.startPredictive()
        try {
            events.collect { motion.predict(it.progress) }
            motion.finishPredictive(true)
        } catch (_: CancellationException) {
            motion.finishPredictive(false)
        }
    }

    CompositionLocalProvider(LocalPaneMotion provides motion) {
        Box(Modifier.fillMaxSize().clipToBounds().onSizeChanged { motion.widthPx = it.width }) {
            // Keep the parent out of composition at rest. During a preview it is visual only.
            if (parent != null && motion.moving) {
                CompositionLocalProvider(LocalIsCurrentEntry provides false, LocalNavigateBack provides null) {
                    Box(
                        Modifier.fillMaxSize()
                            .clearAndSetSemantics { }
                            .pointerInput(Unit) {
                                awaitPointerEventScope {
                                    while (true) awaitPointerEvent(PointerEventPass.Initial).changes.forEach { it.consume() }
                                }
                            }
                            .graphicsLayer {
                                translationX = -direction * size.width / 3f * (1f - abs(motion.progress))
                            }
                    ) { parent.Content() }
                }
            }
            CompositionLocalProvider(LocalIsCurrentEntry provides true, LocalNavigateBack provides navigateBack) {
                Box(
                    Modifier.fillMaxSize()
                        .draggable(
                            enabled = swipeEnabled && parent != null,
                            state = rememberDraggableState { motion.dragBy(it) },
                            orientation = Orientation.Horizontal,
                            reverseDirection = rtl,
                            onDragStarted = { motion.startDrag() },
                            onDragStopped = { motion.stopDrag(it, flingThreshold) }
                        )
                        .graphicsLayer { translationX = direction * size.width * abs(motion.progress) }
                ) { current.Content() }
            }
        }
    }
}
