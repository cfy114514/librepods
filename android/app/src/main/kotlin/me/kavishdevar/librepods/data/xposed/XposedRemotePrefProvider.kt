package me.kavishdevar.librepods.data.xposed

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

object XposedRemotePrefProvider {
    internal val vendorSetting = DisplayedPreference(XposedRemotePrefImpl(), "vendor_id_hook")
}

/** Share a display value across screens. Operations that depend on the setting must
 * check the remote value at the point of use, even if the display still says "on". */
internal class DisplayedPreference(private val remote: XposedRemotePref, private val key: String) {
    private val snapshot = MutableStateFlow(false)
    val displayed = snapshot.asStateFlow()

    fun readCurrent(): Boolean = try {
        remote.getBoolean(key, false)
    } catch (_: Exception) {
        false
    }

    @Synchronized
    fun refresh() {
        snapshot.value = readCurrent()
    }

    @Synchronized
    fun set(enabled: Boolean) {
        try {
            remote.putBoolean(key, enabled)
        } catch (_: Exception) {
            // A service can disappear while settings is visible.
        }
        refresh()
    }
}
