package me.kavishdevar.librepods.presentation.screens.apple

import androidx.compose.ui.geometry.Offset
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/** Project three great circles from a shared orthonormal basis. All vertices
 * use the same rotation, camera position and drawing surface for a frame. */
internal class MotionOrbit {
    companion object {
        const val STEPS = 36
        private val cosine = FloatArray(STEPS) { cos(it * 2.0 * PI / STEPS).toFloat() }
        private val sine = FloatArray(STEPS) { sin(it * 2.0 * PI / STEPS).toFloat() }
    }
    private val basis = FloatArray(9)
    private val order = IntArray(3)

    fun set(q: FloatArray) {
        val (x, y, z, w) = q
        // Columns of the rotation matrix, ordered X, Y, Z.
        basis[0] = 1f - 2f * (y * y + z * z)
        basis[1] = 2f * (x * y + w * z)
        basis[2] = 2f * (x * z - w * y)
        basis[3] = 2f * (x * y - w * z)
        basis[4] = 1f - 2f * (x * x + z * z)
        basis[5] = 2f * (y * z + w * x)
        basis[6] = 2f * (x * z + w * y)
        basis[7] = 2f * (y * z - w * x)
        basis[8] = 1f - 2f * (x * x + y * y)
        for (axis in 0..2) {
            var i = axis
            while (i > 0 && depth(order[i - 1]) > depth(axis)) {
                order[i] = order[i - 1]
                i--
            }
            order[i] = axis
        }
    }

    fun depth(axis: Int) = basis[axis * 3 + 2]

    fun axisAtDepth(i: Int) = order[i]

    private fun project(x: Float, y: Float, z: Float): Offset {
        val factor = .85f * 2.8f / (2.8f - z * .6f)
        return Offset(x * factor, -y * factor)
    }

    fun axis(i: Int) = project(basis[i * 3], basis[i * 3 + 1], depth(i))

    fun point(plane: Int, vertex: Int): Offset {
        val a = if (plane == 0) 3 else 0
        val b = if (plane == 2) 3 else 6
        val u = cosine[vertex]
        val v = sine[vertex]
        return project(
            basis[a] * u + basis[b] * v,
            basis[a + 1] * u + basis[b + 1] * v,
            basis[a + 2] * u + basis[b + 2] * v
        )
    }
}
