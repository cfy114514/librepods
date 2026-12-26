package me.kavishdevar.librepods.presentation.screens.settings.appearance

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.core.graphics.ColorUtils
import java.util.Locale

internal data class ThemeSeed(val hue: Float, val saturation: Float, val lightness: Float) {
    val color: Color get() = Color.hsl(hue, saturation, lightness)

    companion object {
        fun from(color: Color): ThemeSeed {
            val hsl = FloatArray(3)
            ColorUtils.colorToHSL(color.toArgb(), hsl)
            return ThemeSeed(hsl[0], hsl[1], hsl[2])
        }

        fun parse(text: String): Color? {
            val raw = text.trim().removePrefix("#")
            if (raw.length != 6 || !raw.all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' }) return null
            return Color(0xff000000.toInt() or raw.toInt(16))
        }
    }
}

internal fun Color.seedHex() = String.format(Locale.ROOT, "#%06X", toArgb() and 0xffffff)
