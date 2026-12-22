package me.kavishdevar.librepods.presentation.design

import android.util.Log
import com.kyant.backdrop.BackdropEffectScope
import com.kyant.backdrop.effects.lens

@Volatile private var supported = true

/** Keep the base material and blur if this device cannot compile the optional refraction shader. */
internal fun BackdropEffectScope.glassLens(
    refractionHeight: Float,
    refractionAmount: Float,
    depthEffect: Boolean = false,
    chromaticAberration: Boolean = false
) {
    if (!supported) return
    try {
        lens(refractionHeight, refractionAmount, depthEffect, chromaticAberration)
    } catch (_: IllegalArgumentException) {
        supported = false
        Log.w("GlassLens", "Runtime shader unsupported, using plain backdrop")
    }
}
