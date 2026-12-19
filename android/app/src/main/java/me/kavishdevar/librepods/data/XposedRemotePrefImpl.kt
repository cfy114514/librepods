package me.kavishdevar.librepods.data

import android.util.Log
import me.kavishdevar.librepods.utils.XposedServiceHolder

internal const val XPOSED_PREFERENCES_GROUP = "me.kavishdevar.librepods"

class XposedRemotePrefImpl : XposedRemotePref {
    override fun getBoolean(key: String, def: Boolean): Boolean {
        val lease = XposedServiceHolder.captureConnection() ?: return def
        return try {
            val value = lease.service.getRemotePreferences(XPOSED_PREFERENCES_GROUP).getBoolean(key, def)
            if (XposedServiceHolder.isCurrent(lease)) value else def
        } catch (error: Exception) {
            Log.w("XposedRemotePref", "Framework preference unavailable: $key", error)
            def
        }
    }
}
