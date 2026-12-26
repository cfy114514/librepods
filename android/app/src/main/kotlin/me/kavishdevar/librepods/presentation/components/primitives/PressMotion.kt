package me.kavishdevar.librepods.presentation.components.primitives

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.GraphicsLayerScope
import kotlin.math.abs
import kotlin.math.tanh

/** Read movement in the layer phase and let one press spring return both axes to rest. */
internal fun GraphicsLayerScope.applyPressMotion(
    progress: Float,
    offset: Offset,
    expansion: Float,
    stretch: Float,
    travel: Float
) {
    val amount = progress.coerceIn(0f, 1.08f)
    val extent = size.minDimension.coerceAtLeast(1f)
    val x = tanh(offset.x / extent)
    val y = tanh(offset.y / extent)
    translationX = extent * travel * x * amount
    translationY = extent * travel * y * amount
    scaleX = 1f + (expansion + stretch * abs(x)) * amount
    scaleY = 1f + (expansion + stretch * abs(y)) * amount
}
