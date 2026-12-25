package me.kavishdevar.librepods.presentation.widgets

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.os.BatteryManager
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
    val label: Int, val text: Int, val progress: Int, val charging: Int, val ring: Int, val icon: Int
)

private val phoneSlot = Slot(R.string.phone, R.id.phone_battery_widget, R.id.phone_battery_progress,
    R.id.phone_charging_icon, R.id.phone_widget_ring, R.drawable.ic_smartphone)
private val leftSlot = Slot(R.string.left, R.id.left_battery_widget, R.id.left_battery_progress,
    R.id.left_charging_icon, R.id.left_widget_ring, R.drawable.airpods_pro_left_notification)
private val rightSlot = Slot(R.string.right, R.id.right_battery_widget, R.id.right_battery_progress,
    R.id.right_charging_icon, R.id.right_widget_ring, R.drawable.airpods_pro_right_notification)
private val caseSlot = Slot(R.string.case_alt, R.id.case_battery_widget, R.id.case_battery_progress,
    R.id.case_charging_icon, R.id.case_widget_ring, R.drawable.airpods_pro_case_notification)
private val headsetSlot = leftSlot.copy(label = R.string.headphones, icon = R.drawable.ic_widget_headphones)

internal fun phoneReading(context: Context): DisplayBattery {
    val battery = context.getSystemService(BatteryManager::class.java)
    val level = battery.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY).takeIf { it in 0..100 }
    val charging = battery.getIntProperty(BatteryManager.BATTERY_PROPERTY_STATUS) == BatteryManager.BATTERY_STATUS_CHARGING
    return DisplayBattery(0, level, charging)
}

/** Shared data binding keeps the two layouts consistent, including accessibility and history. */
internal fun batteryViews(
    context: Context,
    readings: List<DisplayBattery>,
    phone: DisplayBattery?,
    material: Boolean = BatteryWidget.materialEnabled(context)
): RemoteViews {
    val layout = if (material) R.layout.battery_widget_material else R.layout.battery_widget
    val views = RemoteViews(context.packageName, layout)
    views.setOnClickPendingIntent(R.id.battery_widget, BatteryWidget.openApp(context))

    fun bind(slot: Slot, reading: DisplayBattery?) {
        val level = reading?.level?.takeIf { it in 0..100 }
        val historical = level != null && reading.historical
        val charging = level != null && !historical && reading.charging
        val value = level?.let { "$it%" } ?: "—"
        val observedAt = reading?.observedAt
        val description = when {
            level == null -> context.getString(R.string.widget_unknown)
            historical && observedAt != null -> context.getString(R.string.battery_history_reading, level,
                DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(observedAt)))
            historical -> "$value ${context.getString(R.string.widget_historical)}"
            charging -> "$value, ${context.getString(R.string.widget_charging)}"
            else -> value
        }
        views.setContentDescription(slot.text, "${context.getString(slot.label)}, $description")
        views.setTextViewText(slot.text, if (historical) "$value*" else value)
        if (material) {
            views.setImageViewBitmap(slot.ring, batteryRing(context, slot.icon, level, charging, historical))
        } else {
            views.setProgressBar(slot.progress, 100, level ?: 0, false)
            views.setViewVisibility(slot.charging, if (charging) View.VISIBLE else View.GONE)
        }
    }

    val headset = readings.singleOrNull()?.component == DisplayBattery.HEADSET
    val first = if (headset) headsetSlot else leftSlot
    if (!material) views.setImageViewResource(R.id.left_widget_icon, first.icon)
    bind(first, readings.firstOrNull())
    for (container in listOf(R.id.right_battery_widget_container, R.id.case_battery_widget_container)) {
        views.setViewVisibility(container, if (headset) View.GONE else View.VISIBLE)
    }
    if (!headset) {
        bind(rightSlot, readings.getOrNull(1))
        bind(caseSlot, readings.getOrNull(2))
    }
    views.setViewVisibility(R.id.phone_battery_widget_container, if (phone == null) View.GONE else View.VISIBLE)
    if (phone != null) bind(phoneSlot, phone)
    return views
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
