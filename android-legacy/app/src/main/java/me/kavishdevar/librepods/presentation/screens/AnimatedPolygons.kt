package me.kavishdevar.librepods.presentation.screens

import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.LoadingIndicator
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.graphics.shapes.RoundedPolygon

/** The surrounding button provides the action and accessible label. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun AnimatedPolygons(
    modifier: Modifier, shapes: List<RoundedPolygon>, color: Color, animate: Boolean, progress: () -> Float = { 1f }
) {
    val decoration = modifier.clearAndSetSemantics {}
    if (animate) LoadingIndicator(decoration, color, shapes)
    else LoadingIndicator(progress, decoration, color, shapes)
}
