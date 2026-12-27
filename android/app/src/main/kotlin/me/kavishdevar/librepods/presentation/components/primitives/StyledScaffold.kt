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

package me.kavishdevar.librepods.presentation.components.primitives

import me.kavishdevar.librepods.R
import androidx.compose.ui.res.stringResource
import android.annotation.SuppressLint
import android.graphics.RenderEffect
import android.graphics.Shader
import android.view.RoundedCorner
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import dev.chrisbanes.haze.HazeInput
import dev.chrisbanes.haze.blur.hazeBlur
import dev.chrisbanes.haze.hazeSource
import dev.chrisbanes.haze.rememberHazeState
import me.kavishdevar.librepods.data.app.ColorStyle
import me.kavishdevar.librepods.data.app.DesignSystem
import me.kavishdevar.librepods.presentation.design.LocalDesign
import me.kavishdevar.librepods.presentation.design.LocalGlassEffects
import me.kavishdevar.librepods.presentation.icons.LocalIcons
import me.kavishdevar.librepods.presentation.navigation.LocalIsCurrentEntry
import me.kavishdevar.librepods.presentation.navigation.LocalSharedTransitionScope
import me.kavishdevar.librepods.presentation.navigation.LocalPaneMotion

@Composable
fun StyledScaffold(
    modifier: Modifier = Modifier,
    visible: Boolean = true,
    title: String,
    navigateBack: (() -> Unit)?,
    actionButtons: List<@Composable (hazeInput: HazeInput) -> Unit> = emptyList(),
    snackbarHostState: SnackbarHostState = remember { SnackbarHostState() },
    content: @Composable BoxScope.(topPadding: Dp, bottomPadding: Dp) -> Unit
) {
    val design = LocalDesign.current

    val surface = if (design.colorStyle == ColorStyle.Custom) MaterialTheme.colorScheme.surface
        else MaterialTheme.colorScheme.surfaceContainer
    val density = LocalDensity.current
    // At large text sizes the scrolling lines remain recognizable through the
    // glass. Keep just the toolbar opaque without changing the user's theme.
    val largeText = density.fontScale > 1.3f
    val useBlur = !largeText && LocalGlassEffects.current &&
        (design.system == DesignSystem.Apple || design.blurTopBarInMaterial)
    // A disabled blur can still leave a translucent tint. Skip both capture and blending
    // when reduced transparency is requested or the renderer cannot draw the effect.
    val hazeState = if (useBlur) rememberHazeState() else null
    val source = if (hazeState == null) Modifier else Modifier.hazeSource(hazeState)
    val input = hazeState?.let { HazeInput.Sources(it) } ?: HazeInput.Content

    val windowInsets = LocalView.current.rootWindowInsets

    val topRadius = with(density) {
        windowInsets
            ?.getRoundedCorner(RoundedCorner.POSITION_TOP_LEFT)
            ?.radius
            ?.toDp() ?: 0.dp
    }
    val bottomRadius = with(density) {
        windowInsets
            ?.getRoundedCorner(RoundedCorner.POSITION_BOTTOM_LEFT)
            ?.radius
            ?.toDp() ?: 0.dp
    }

    val screenCutoutShape = RoundedCornerShape(topStart = topRadius, topEnd = topRadius, bottomStart = bottomRadius, bottomEnd = bottomRadius)

    when (design.system) {
        DesignSystem.Material -> {
            Scaffold(
                containerColor = surface,
                snackbarHost = { SnackbarHost(snackbarHostState) },
                modifier = Modifier
                    .then(
                        if (MaterialTheme.colorScheme.surface.luminance() > 0.5) Modifier.shadow(
                            elevation = 36.dp,
                            shape = screenCutoutShape,
                            ambientColor = Color.Black,
                            spotColor = Color.Black
                        ) else Modifier.shadow(
                            elevation = 36.dp,
                            shape = screenCutoutShape,
                            ambientColor = Color.Gray,
                            spotColor = Color.Gray
                        )
                    )
                    .clip(screenCutoutShape),
                topBar = {
                    AnimatedVisibility(
                        visible = visible,
                        enter = fadeIn() + slideInVertically(initialOffsetY = { -it }),
                        exit = fadeOut() + slideOutVertically(targetOffsetY = { -it })
                    ) {
                        TopAppBar(
                            navigationIcon = {
                                if (navigateBack != null) {
                                    Row {
                                        Spacer(modifier = Modifier.width(12.dp))
                                        FilledTonalIconButton(
                                            onClick = materialClick(navigateBack),
                                            modifier = Modifier
                                                .minimumInteractiveComponentSize()
                                                .size(
                                                    IconButtonDefaults.mediumContainerSize(
                                                        IconButtonDefaults.IconButtonWidthOption.Narrow
                                                    )
                                                ),
                                            shape = IconButtonDefaults.mediumRoundShape
                                        ) {
                                            Icon(
                                                Icons.AutoMirrored.Default.ArrowBack,
                                                contentDescription = stringResource(R.string.back),
                                                modifier = Modifier.size(IconButtonDefaults.mediumIconSize),
                                            )
                                        }
                                    }
                                }
                            },
                            title = {
                                // The expressive display face is deliberately wide. At large
                                // text sizes let the normal title use the app bar's own insets.
                                val type = if (largeText) MaterialTheme.typography.titleLarge
                                    else MaterialTheme.typography.titleLargeEmphasized
                                Crossfade(targetState = title) {
                                    Text(
                                        text = it,
                                        autoSize = TextAutoSize.StepBased(15.sp, type.fontSize, 1.sp),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.semantics { heading() }.then(
                                            if (largeText) Modifier else Modifier.padding(
                                                start = if (navigateBack != null) 8.dp else 12.dp, end = 12.dp
                                            )
                                        ),
                                        style = type
                                    )
                                }
                            },
                            actions = {
                                actionButtons.forEach { actionButton ->
                                    actionButton(input)
                                }
                                Spacer(modifier = Modifier.width(12.dp))
                            },
                            modifier = if (useBlur) Modifier.hazeBlur(input = input) else Modifier,
                            colors = TopAppBarDefaults.topAppBarColors().copy(containerColor = if (useBlur) Color.Transparent else surface)
                        )
                    }
                },
            ) { paddingValues ->
                Box(
                    modifier = modifier
                        .then(
                            if (visible) Modifier.padding(
                                start = paddingValues.calculateStartPadding(
                                    LocalLayoutDirection.current
                                ),
                                end = paddingValues.calculateEndPadding(LocalLayoutDirection.current)
                            ) else Modifier
                        )
                        .fillMaxSize()
                        .then(source)
                        .clip(screenCutoutShape)
                ) {
                    content(paddingValues.calculateTopPadding(), paddingValues.calculateBottomPadding())
                }
            }
        }
        DesignSystem.Apple -> {
            Scaffold(
                containerColor = surface,
                snackbarHost = { SnackbarHost(snackbarHostState) },
                modifier = Modifier
                    .then(
                        if (MaterialTheme.colorScheme.surface.luminance() > 0.5) Modifier.shadow(
                            elevation = 36.dp,
                            shape = screenCutoutShape,
                            ambientColor = Color.Black,
                            spotColor = Color.Black
                        ) else Modifier.shadow(
                            elevation = 36.dp,
                            shape = screenCutoutShape,
                            ambientColor = Color.Gray,
                            spotColor = Color.Gray
                        )
                    )
                    .clip(screenCutoutShape)
            ) { paddingValues ->
                val topPadding = paddingValues.calculateTopPadding()
                val bottomPadding = paddingValues.calculateBottomPadding()
                val startPadding = paddingValues.calculateStartPadding(LocalLayoutDirection.current)
                val endPadding = paddingValues.calculateEndPadding(LocalLayoutDirection.current)

                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .clip(screenCutoutShape)
                        .padding(start = startPadding, end = endPadding)
                ) {
                    val direction = if (LocalLayoutDirection.current == LayoutDirection.Rtl) -1f else 1f
                    val isCurrentEntry = LocalIsCurrentEntry.current
                    val motion = LocalPaneMotion.current
                    var sharedTransitionScope = LocalSharedTransitionScope.current

                    val showBackButton = if (motion?.moving == true) !isCurrentEntry else navigateBack != null
                    // Buttons already leave 12 dp on each side of their 48 dp touch target.
                    val buttonInset = if (largeText) 0.dp else 8.dp
                    val trailingWidth = remember(actionButtons.size, density) {
                        mutableIntStateOf(with(density) { (72.dp * actionButtons.size).roundToPx() })
                    }

                    @SuppressLint("UnusedSharedTransitionModifierParameter")
                    if (sharedTransitionScope == null) {
                        SharedTransitionScope {
                            sharedTransitionScope = this
                        }
                    }

                    sharedTransitionScope = sharedTransitionScope!!


                    with(sharedTransitionScope) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .renderInSharedTransitionScopeOverlay(
                                    zIndexInOverlay = 1f,
                                    renderInOverlay = { motion?.moving == true }
                                )
                                .then(source)
                        )
                    }

                    if (showBackButton) {
                        with(sharedTransitionScope) {
                            Box(
                                modifier = Modifier
                                    .zIndex(3f)
                                    .padding(top = topPadding + 4.dp, start = buttonInset)
                                    .align(Alignment.TopStart)
                                    .pointerInput(Unit) {
                                        awaitPointerEventScope {
                                            while (true) {
                                                awaitFirstDown(requireUnconsumed = false)

                                                do {
                                                    val event = awaitPointerEvent()

                                                    event.changes.forEach { change ->
                                                        change.consume()
                                                    }
                                                } while (event.changes.any { it.pressed })
                                            }
                                        }
                                    }
                                    .renderInSharedTransitionScopeOverlay(
                                        zIndexInOverlay = 3f,
                                        renderInOverlay = {
                                            !isCurrentEntry && motion?.moving == true
                                        }
                                    )
                                    .graphicsLayer {
                                        if (!isCurrentEntry && motion != null && motion.progress < 0f) {
                                            val progress = (-motion.progress).coerceIn(0f, 1f)

                                            translationX = direction * (motion.widthPx / 3f) * (1f - progress)

                                            if (navigateBack == null) {
                                                val eased = progress * progress * (3f - 2f * progress)

                                                val scale = 1f - 0.18f * eased
                                                scaleX = scale
                                                scaleY = scale

                                                alpha = 1f - 0.28f * eased

                                                val blur = 8f * progress
                                                renderEffect = RenderEffect.createBlurEffect(
                                                    blur,
                                                    blur,
                                                    Shader.TileMode.DECAL
                                                ).asComposeRenderEffect()
                                            }
                                        }
                                    }
                            ) {
                                StyledIconButton(
                                    onClick = { navigateBack?.invoke() },
                                    hazeInput = input
                                ) {
                                    Icon(
                                        imageVector = LocalIcons.current.ArrowBack,
                                        contentDescription = stringResource(R.string.back),
                                        modifier = Modifier.size(16.dp),
                                        tint = MaterialTheme.colorScheme.onBackground,
                                    )
                                }
                            }
                        }
                    }

                    AnimatedVisibility(
                        visible = visible,
                        enter = fadeIn() + scaleIn(
                            initialScale = 0f,
                            animationSpec = tween()
                        ),
                        exit = fadeOut() + scaleOut(
                            targetScale = 0.5f,
                            animationSpec = tween(100)
                        ),
                        modifier = Modifier
                            .zIndex(2f)
                            .height(64.dp + topPadding)
                            .fillMaxWidth()
                    ){
                        Box(
                            modifier = if (hazeState == null) Modifier.background(surface) else Modifier
                                .hazeSource(state = hazeState, zIndex = 1f, key = "titleBar")
                                .hazeBlur(input = input)
                        ) {

                            Crossfade(
                                targetState = title,
                                modifier = Modifier.padding(top = topPadding).height(56.dp)
                            ) { label ->
                                AppleToolbarTitle(label, showBackButton, buttonInset) { trailingWidth.intValue }
                            }
                        }
                    }

                    AnimatedVisibility(
                        visible = visible && actionButtons.isNotEmpty(),
                        enter = fadeIn() + scaleIn(
                            initialScale = 0f,
                            animationSpec = tween()
                        ),
                        exit = fadeOut() + scaleOut(
                            targetScale = 0.5f,
                            animationSpec = tween(100)
                        ),
                        modifier = Modifier
                            .zIndex(3f)
                            .padding(top = topPadding + 4.dp, end = buttonInset)
                            .align(Alignment.TopEnd)
                            .pointerInput(Unit) {
                                awaitPointerEventScope {
                                    while (true) {
                                        awaitFirstDown(requireUnconsumed = false)

                                        do {
                                            val event = awaitPointerEvent()

                                            event.changes.forEach { change ->
                                                change.consume()
                                            }
                                        } while (event.changes.any { it.pressed })
                                    }
                                }
                            }
                    ) {
                        Row(Modifier.onSizeChanged { trailingWidth.intValue = it.width }) {
                            actionButtons.forEach { actionButton ->
                                actionButton(input)
                            }
                        }
                    }

                    Box(
                        modifier = modifier
                            .then(source)
                            .fillMaxSize()
                    ) {
                        content(topPadding + 64.dp, bottomPadding)
                    }
                }
            }
        }
    }
}

/** Center short titles on the whole pane. Long titles can use the unused space
 * opposite the back button, but never draw behind controls or wrap onto the page. */
@Composable
private fun AppleToolbarTitle(title: String, back: Boolean, buttonInset: Dp, actionWidth: () -> Int) {
    val type = MaterialTheme.typography.titleLarge
    Layout(
        content = {
            Text(
                title,
                modifier = Modifier.semantics { heading() },
                style = type.copy(lineHeight = 1.15.em),
                autoSize = TextAutoSize.StepBased(15.sp, type.fontSize, 1.sp),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        },
        modifier = Modifier.fillMaxSize()
    ) { measurables, constraints ->
        val width = constraints.maxWidth
        val height = constraints.maxHeight
        val start = (if (back) 72.dp + buttonInset else 12.dp).roundToPx().coerceAtMost(width)
        val end = maxOf(12.dp.roundToPx(), actionWidth() + buttonInset.roundToPx())
        val room = (width - start - end).coerceAtLeast(0)
        val text = measurables.single().measure(constraints.copy(minWidth = 0, maxWidth = room, minHeight = 0))
        val x = ((width - text.width) / 2).coerceIn(start, start + room - text.width)
        layout(width, height) {
            text.placeRelative(x, (height - text.height) / 2)
        }
    }
}
