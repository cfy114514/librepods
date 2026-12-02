package me.kavishdevar.librepods.bluetooth

import android.content.Context
import android.content.SharedPreferences
import android.os.SystemClock
import android.provider.Settings

/** One opening from this phone boot. Kept outside the backed-up user settings. */
internal class PopupLidCheckpoint private constructor(
    private val preferences: SharedPreferences,
    private val bootCount: Int
) : ProcessBleLidHistory.Checkpoint {
    override fun read(): ProcessBleLidHistory.Opening? {
        val stored = try {
            preferences.getString(OPENING, null)
        } catch (_: ClassCastException) {
            return null
        }
        val parts = stored?.split(':', limit = 4) ?: return null
        if (parts.size != 4 || parts[0].toIntOrNull() != bootCount) return null
        val timestamp = parts[1].toLongOrNull()?.takeIf { it in 0..SystemClock.elapsedRealtimeNanos() } ?: return null
        val counter = parts[2].toIntOrNull()?.takeIf { it in 0..7 } ?: return null
        return ProcessBleLidHistory.Opening(parts[3], timestamp, counter)
    }

    override fun write(opening: ProcessBleLidHistory.Opening?) {
        val edit = preferences.edit()
        if (opening == null) {
            edit.remove(OPENING)
        } else {
            edit.putString(OPENING, "$bootCount:${opening.timestampNanos}:${opening.counter}:${opening.identity}")
        }
        edit.apply()
    }

    companion object {
        private const val OPENING = "opening"

        fun open(context: Context): PopupLidCheckpoint? {
            val bootCount = try {
                Settings.Global.getInt(context.contentResolver, Settings.Global.BOOT_COUNT, -1)
            } catch (_: SecurityException) {
                return null
            }
            if (bootCount < 0) return null
            val preferences = context.getSharedPreferences("ble_popup_runtime", Context.MODE_PRIVATE)
            return PopupLidCheckpoint(preferences, bootCount)
        }
    }
}
