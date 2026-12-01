package me.kavishdevar.librepods.presentation.screens

import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.toPath
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.center
import androidx.compose.ui.graphics.Matrix
import androidx.compose.ui.graphics.Path
import androidx.graphics.shapes.Morph
import kotlin.math.min

/** Reuses the path and its transform across animation frames. */
internal class CenteredMorphPath {
    private val path = Path()
    private val matrix = Matrix()

    @OptIn(ExperimentalMaterial3Api::class)
    fun get(morph: Morph, progress: Float, size: Size, fraction: Float): Path {
        val outline = morph.toPath(progress, path = path)
        val bounds = outline.getBounds()
        val scale = min(size.width / bounds.width, size.height / bounds.height) * fraction
        matrix.reset()
        matrix.scale(scale, scale)
        outline.transform(matrix)
        outline.translate(size.center - outline.getBounds().center)
        return outline
    }
}
