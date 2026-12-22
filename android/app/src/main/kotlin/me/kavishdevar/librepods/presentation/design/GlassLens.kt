package me.kavishdevar.librepods.presentation.design

import androidx.compose.runtime.staticCompositionLocalOf
import android.graphics.RuntimeShader
import com.kyant.backdrop.highlight.Highlight
import android.util.Log
import com.kyant.backdrop.BackdropEffectScope
import com.kyant.backdrop.effects.lens

@Volatile private var supported = true

// Some Skia builds expose RuntimeShader but reject the color qualifier used by the backdrop
// library. The highlight is drawn in a separate modifier, outside the lens exception handler.
internal val supportsGlassShaders by lazy {
    try {
        RuntimeShader("layout(color) uniform half4 tint; half4 main(float2 p) { return tint; }")
        true
    } catch (_: IllegalArgumentException) {
        false
    }
}

internal val LocalGlassEffects = staticCompositionLocalOf { false }

internal fun glassHighlight(enabled: Boolean, preferred: Highlight = Highlight.Default): Highlight =
    if (enabled) preferred else Highlight.Plain.copy(alpha = preferred.alpha)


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
