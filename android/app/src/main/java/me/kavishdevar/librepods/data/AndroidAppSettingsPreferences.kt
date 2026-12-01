package me.kavishdevar.librepods.data

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.Dispatchers

/** One application store; opening/reading/registering/committing is deferred to its IO worker. */
internal object AppSettingsPreferenceStores {
    private var current: AppSettingsPreferences? = null
    @Synchronized fun get(context: Context): AppSettingsPreferences = current ?: run {
        val application = context.applicationContext
        AppSettingsPreferences(Dispatchers.IO) { AndroidBackend(application) }.also { current = it }
    }

    private class AndroidBackend(context: Context) : AppSettingsPreferenceBackend {
        private val prefs by lazy { context.getSharedPreferences("settings", Context.MODE_PRIVATE) }
        private val keys = AppSetting.entries.map { it.nameInPreferences }.toSet()
        private var registered: SharedPreferences.OnSharedPreferenceChangeListener? = null
        override fun read() = AppSetting.snapshot(prefs.all)
        override fun write(changes: Map<AppSetting, Any?>): Boolean = prefs.editSettings(changes).commit()
        override fun register(listener: () -> Unit) {
            check(registered == null)
            val callback = SharedPreferences.OnSharedPreferenceChangeListener { _, key -> if (key == null || key in keys) listener() }
            registered = callback
            prefs.registerOnSharedPreferenceChangeListener(callback)
        }
        override fun unregister(listener: () -> Unit) {
            registered?.let { prefs.unregisterOnSharedPreferenceChangeListener(it) }
            registered = null
        }
    }
}

internal fun SharedPreferences.editSettings(changes: Map<AppSetting, Any?>): SharedPreferences.Editor = edit().apply {
    for ((key, value) in changes) {
        val name = key.nameInPreferences
        when (value) {
            null -> remove(name)
            is Boolean -> putBoolean(name, value)
            is Int -> putInt(name, value)
            is Long -> putLong(name, value)
            is String -> putString(name, value)
        }
    }
}
