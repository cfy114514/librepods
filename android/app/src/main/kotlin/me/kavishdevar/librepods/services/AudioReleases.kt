package me.kavishdevar.librepods.services

import android.content.Context
import android.os.SystemClock
import android.provider.Settings
import androidx.annotation.MainThread
import androidx.annotation.WorkerThread
import androidx.core.content.edit
import me.kavishdevar.librepods.core.bluetooth.MacAddress

/**
 * Restarting the service or resuming BLE scans can make a case left open after
 * Android disconnected audio look like a fresh discovery. Remember that release
 * for this boot only. Expiry never schedules a connection or wakes the device.
 */
internal class AudioReleases(
    private val boot: Int,
    private val elapsed: () -> Long,
    saved: Map<String, *>,
    private val write: (String, String?) -> Unit
) {
    private data class Release(val time: Long, val sawOpen: Boolean)
    private val releases = mutableMapOf<String, Release>()

    init {
        val now = elapsed()
        for ((key, raw) in saved) {
            val fields = (raw as? String)?.split(':', limit = 3)
            val time = fields?.getOrNull(1)?.toLongOrNull()
            val lid = fields?.getOrNull(2)?.toBooleanStrictOrNull()
            if (boot >= 0 && fields?.firstOrNull() == boot.toString() && time != null &&
                time in 0..now && now - time < MAX_AGE && lid != null && validAddress.matches(key)) {
                releases[key] = Release(time, lid)
            } else {
                write(key, null)
            }
        }
    }

    @MainThread fun remember(address: MacAddress, lidOpen: Boolean) {
        put(address.value.uppercase(), Release(elapsed(), lidOpen))
    }

    private fun put(key: String, release: Release) {
        releases[key] = release
        if (boot >= 0) write(key, "$boot:${release.time}:${release.sawOpen}")
    }

    @MainThread fun clear(address: MacAddress) {
        val key = address.value.uppercase()
        if (releases.remove(key) != null && boot >= 0) write(key, null)
    }

    /** A scan gap is not a closed lid. Consume the closing report itself, too. */
    @MainThread fun suppress(address: MacAddress, lidOpen: Boolean?): Boolean {
        val key = address.value.uppercase()
        val entry = releases[key] ?: return false
        val now = elapsed()
        if (now < entry.time || now - entry.time >= MAX_AGE) {
            clear(address)
            return false
        }
        if (lidOpen == true && !entry.sawOpen) put(key, entry.copy(sawOpen = true))
        if (lidOpen == false && entry.sawOpen) clear(address)
        return true
    }

    companion object {
        private const val MAX_AGE = 5 * 60_000L
        private val validAddress = Regex("([0-9A-F]{2}:){5}[0-9A-F]{2}")

        @WorkerThread fun load(context: Context): AudioReleases {
            val boot = runCatching {
                Settings.Global.getInt(context.contentResolver, Settings.Global.BOOT_COUNT, -1)
            }.getOrDefault(-1)
            val prefs = context.getSharedPreferences("audio_releases_v1", Context.MODE_PRIVATE)
            return AudioReleases(boot, SystemClock::elapsedRealtime, prefs.all) { key, value ->
                prefs.edit { if (value == null) remove(key) else putString(key, value) }
            }
        }
    }
}
