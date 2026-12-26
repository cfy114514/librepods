package me.kavishdevar.librepods.presentation.navigation

import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** Positions use the physical window origin because a hinge is not relative to reading order. */
internal data class FoldGap(val vertical: Boolean, val start: Dp, val end: Dp)

internal data class PaneBounds(val left: Dp, val top: Dp, val width: Dp, val height: Dp) {
    fun centered(maxWidth: Dp): PaneBounds {
        if (width <= maxWidth) return this
        return copy(left = left + (width - maxWidth) / 2, width = maxWidth)
    }
}

internal data class DeviceWindow(
    val content: PaneBounds,
    val navigation: PaneBounds? = null,
    val tabletop: Boolean = false
)

internal fun deviceWindow(
    width: Dp,
    height: Dp,
    allowNavigation: Boolean,
    rtl: Boolean = false,
    fontScale: Float = 1f,
    gap: FoldGap? = null
): DeviceWindow {
    val full = PaneBounds(0.dp, 0.dp, width, height)
    val largeType = fontScale >= 1.5f
    val navMin = if (largeType) 320.dp else 284.dp
    val pageMin = if (largeType) 400.dp else 352.dp
    val pageLimit = if (allowNavigation) 760.dp else 920.dp

    if (gap != null) {
        // Discard a stale feature during rotation. A separating fold can have zero thickness.
        val extent = if (gap.vertical) width else height
        if (gap.start > 0.dp && gap.end >= gap.start && gap.end < extent) {
            if (gap.vertical) {
                val left = full.copy(width = gap.start)
                val right = full.copy(left = gap.end, width = width - gap.end)
                val navigation = if (rtl) right else left
                val content = if (rtl) left else right
                if (allowNavigation && navigation.width >= navMin && content.width >= pageMin && height >= 380.dp) {
                    return DeviceWindow(content.centered(860.dp), navigation.centered(600.dp))
                }
                return DeviceWindow((if (left.width > right.width) left else right).centered(pageLimit))
            }

            val top = full.copy(height = gap.start)
            val bottom = full.copy(top = gap.end, height = height - gap.end)
            if (allowNavigation && width >= 320.dp && top.height >= 220.dp && bottom.height >= 280.dp) {
                return DeviceWindow(bottom.centered(860.dp), top.centered(1040.dp), tabletop = true)
            }
            return DeviceWindow((if (top.height > bottom.height) top else bottom).centered(pageLimit))
        }
    }

    val breakpoint = if (largeType) 840.dp else 760.dp
    if (!allowNavigation || width < breakpoint || height < 440.dp) return DeviceWindow(full.centered(pageLimit))

    val canvas = full.centered(1240.dp)
    val navWidth = (canvas.width * 0.34f).coerceIn(navMin, 400.dp)
    val pageWidth = canvas.width - navWidth
    return DeviceWindow(
        content = canvas.copy(left = if (rtl) canvas.left else canvas.left + navWidth, width = pageWidth),
        navigation = canvas.copy(left = if (rtl) canvas.left + pageWidth else canvas.left, width = navWidth)
    )
}
