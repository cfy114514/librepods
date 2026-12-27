package me.kavishdevar.librepods.presentation.widgets

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.os.BatteryManager
import android.util.TypedValue
import android.view.View
import android.widget.RemoteViews
import androidx.core.content.ContextCompat
import androidx.core.graphics.createBitmap
import me.kavishdevar.librepods.R
import me.kavishdevar.librepods.data.DisplayBattery
import java.text.DateFormat
import java.util.Date
import kotlin.math.PI
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

private data class Slot(
    val label: Int, val text: Int, val icon: Int, val ring: Int,
    val gauge: Int, val glyph: Int, val progress: Int, val charging: Int
)

private val phoneSlot = Slot(
    R.string.phone, R.id.phone_battery_widget, R.drawable.ic_smartphone, R.id.phone_widget_ring,
    R.id.phone_widget_gauge, R.id.phone_widget_icon, R.id.phone_battery_progress, R.id.phone_charging_icon
)
private val leftSlot = Slot(
    R.string.left, R.id.left_battery_widget, R.drawable.airpods_pro_left_notification, R.id.left_widget_ring,
    R.id.left_widget_gauge, R.id.left_widget_icon, R.id.left_battery_progress, R.id.left_charging_icon
)
private val rightSlot = Slot(
    R.string.right, R.id.right_battery_widget, R.drawable.airpods_pro_right_notification, R.id.right_widget_ring,
    R.id.right_widget_gauge, R.id.right_widget_icon, R.id.right_battery_progress, R.id.right_charging_icon
)
private val caseSlot = Slot(
    R.string.case_alt, R.id.case_battery_widget, R.drawable.airpods_pro_case_notification, R.id.case_widget_ring,
    R.id.case_widget_gauge, R.id.case_widget_icon, R.id.case_battery_progress, R.id.case_charging_icon
)
private val headsetSlot = leftSlot.copy(label = R.string.headphones, icon = R.drawable.ic_widget_headphones)

internal fun phoneReading(context: Context): DisplayBattery {
    val battery = context.getSystemService(BatteryManager::class.java)
    val level = battery.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY).takeIf { it in 0..100 }
    val charging = battery.getIntProperty(BatteryManager.BATTERY_PROPERTY_STATUS) == BatteryManager.BATTERY_STATUS_CHARGING
    return DisplayBattery(0, level, charging)
}

/** Prepare the text, time and shared bitmap once per reading, regardless of launcher size. */
private class Reading(
    context: Context,
    private val slot: Slot,
    reading: DisplayBattery?,
    material: Boolean
) {
    private val level = reading?.level?.takeIf { it in 0..100 }
    private val historical = level != null && reading?.historical == true
    private val charging = level != null && !historical && reading?.charging == true
    private val value = level?.let { "$it%" } ?: "—"
    private val text = if (historical) "$value*" else value
    private val ring = if (material) batteryRing(context, slot.icon, level, charging, historical).asShared() else null
    private val description: String

    init {
        val observedAt = reading?.observedAt
        val status = when {
            level == null -> context.getString(R.string.widget_unknown)
            historical && observedAt != null -> context.getString(R.string.battery_history_reading, level,
                DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(observedAt)))
            historical -> "$value ${context.getString(R.string.widget_historical)}"
            charging -> "$value, ${context.getString(R.string.widget_charging)}"
            else -> value
        }
        description = "${context.getString(slot.label)}, $status"
    }

    fun bind(views: RemoteViews, diameter: Int) = with(views) {
        setContentDescription(slot.text, description)
        setTextViewText(slot.text, text)
        setViewLayoutHeight(slot.text, if (diameter <= 22) 13f else 18f, TypedValue.COMPLEX_UNIT_DIP)
        if (ring != null) {
            square(slot.ring, diameter)
            setImageViewBitmap(slot.ring, ring)
        } else {
            square(slot.gauge, diameter)
            square(slot.glyph, diameter / 2)
            square(slot.charging, diameter / 3)
            setImageViewResource(slot.glyph, slot.icon)
            setProgressBar(slot.progress, 100, level ?: 0, false)
            setViewVisibility(slot.charging, if (charging) View.VISIBLE else View.GONE)
        }
    }
}

// Launchers may reapply a layout in place. GONE alone leaves the previous
// percentage, date, accessibility label and ring attached to the hidden slot.
private fun RemoteViews.clearReading(slot: Slot, material: Boolean) {
    setContentDescription(slot.text, null)
    setTextViewText(slot.text, "—")
    if (material) {
        setImageViewResource(slot.ring, 0)
    } else {
        setProgressBar(slot.progress, 100, 0, false)
        setViewVisibility(slot.charging, View.GONE)
    }
}

internal fun batteryViews(
    context: Context,
    readings: List<DisplayBattery>,
    phone: DisplayBattery?,
    material: Boolean = BatteryWidget.materialEnabled(context)
): RemoteViews {
    val headset = readings.singleOrNull()?.component == DisplayBattery.HEADSET
    val openApp = BatteryWidget.openApp(context)
    val cells = buildList {
        add(Reading(context, if (headset) headsetSlot else leftSlot, readings.firstOrNull(), material))
        if (!headset) {
            add(Reading(context, rightSlot, readings.getOrNull(1), material))
            add(Reading(context, caseSlot, readings.getOrNull(2), material))
        }
        if (phone != null) add(Reading(context, phoneSlot, phone, material))
    }
    return widgetLayouts { size ->
        // Headphones have one battery. Never reserve a blank row for the absent case.
        val grid = size.twoRows && !headset
        val layout = when {
            material && grid -> R.layout.battery_widget_material_grid
            material -> R.layout.battery_widget_material
            grid -> R.layout.battery_widget_grid
            else -> R.layout.battery_widget
        }
        val diameter = if (headset && size.twoRows) 52 else size.gauge
        RemoteViews(context.packageName, layout).apply {
            setOnClickPendingIntent(android.R.id.background, openApp)
            val visible = if (headset) View.GONE else View.VISIBLE
            setViewVisibility(R.id.right_battery_widget_container, visible)
            setViewVisibility(R.id.case_battery_widget_container, visible)
            setViewVisibility(R.id.phone_battery_widget_container, if (phone == null) View.GONE else View.VISIBLE)
            if (phone == null) clearReading(phoneSlot, material)
            if (headset) {
                clearReading(rightSlot, material)
                clearReading(caseSlot, material)
            }
            for (cell in cells) cell.bind(this, diameter)
        }
    }
}

/** A static wave denotes charging without timers or animations in the launcher process. */
private fun batteryRing(context: Context, icon: Int, level: Int?, charging: Boolean, historical: Boolean): Bitmap {
    val size = (40f * context.resources.displayMetrics.density).roundToInt().coerceIn(40, 192)
    val bitmap = createBitmap(size, size)
    val canvas = Canvas(bitmap)
    canvas.scale(size / 40f, size / 40f)
    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeWidth = 3f
        color = context.getColor(R.color.widget_track)
    }
    val sweep = (level ?: 0) * 3.6f
    if (sweep < 360f) {
        if (sweep == 0f) canvas.drawCircle(20f, 20f, 16.5f, paint)
        else if (sweep < 330f) canvas.drawArc(3.5f, 3.5f, 36.5f, 36.5f, -75f + sweep, 330f - sweep, false, paint)
    }
    paint.color = context.getColor(R.color.widget_primary)
    if (historical) paint.alpha = 145
    if (charging && sweep > 0f) {
        val wave = Path()
        val steps = ceil(sweep / 2f).toInt()
        for (i in 0..steps) {
            val angle = sweep.toDouble() * i / steps * PI / 180
            val radius = 16.5 + 1.25 * sin(10 * angle)
            val x = (20 + radius * sin(angle)).toFloat()
            val y = (20 - radius * cos(angle)).toFloat()
            if (i == 0) wave.moveTo(x, y) else wave.lineTo(x, y)
        }
        canvas.drawPath(wave, paint)
    } else if (sweep > 0f) {
        canvas.drawArc(3.5f, 3.5f, 36.5f, 36.5f, -90f, sweep, false, paint)
    }
    val foreground = context.getColor(R.color.widget_on_surface)
    fun glyph(resource: Int, x: Int, y: Int, width: Int, tint: Int) {
        ContextCompat.getDrawable(context, resource)?.mutate()?.apply {
            setTint(tint)
            setBounds(x, y, x + width, y + width)
            draw(canvas)
        }
    }
    if (charging) {
        glyph(icon, 8, 11, 18, foreground)
        glyph(R.drawable.ic_power, 20, 14, 12, paint.color)
    } else glyph(icon, 10, 10, 20, foreground)
    return bitmap
}
