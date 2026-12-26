package me.kavishdevar.librepods.presentation.widgets

import android.util.SizeF
import android.util.TypedValue
import android.widget.RemoteViews

/**
 * Launcher cells vary across devices and even between the two sides of a foldable.
 * Let the host pick the closest fitting layout in dp, including during a live resize.
 */
internal enum class WidgetLayout(
    val width: Int,
    val height: Int,
    val gauge: Int,
    val twoRows: Boolean = false
) {
    COMPACT(112, 44, 22),
    SHORT(132, 54, 30),
    BAR(180, 64, 42),
    WIDE(228, 60, 40),
    SQUARE(112, 104, 30, twoRows = true),
    PANEL(168, 124, 40, twoRows = true),
    LARGE(232, 98, 54);

    val minimum = SizeF(width.toFloat(), height.toFloat())
}

internal inline fun widgetLayouts(render: (WidgetLayout) -> RemoteViews): RemoteViews =
    RemoteViews(WidgetLayout.entries.associate { it.minimum to render(it) })

internal fun RemoteViews.square(id: Int, size: Int) {
    setViewLayoutWidth(id, size.toFloat(), TypedValue.COMPLEX_UNIT_DIP)
    setViewLayoutHeight(id, size.toFloat(), TypedValue.COMPLEX_UNIT_DIP)
}
