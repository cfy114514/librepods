package me.kavishdevar.librepods.services

import android.content.SharedPreferences

internal fun CloseableResourceScope.registerPreferenceListener(
    preferences: SharedPreferences, listener: SharedPreferences.OnSharedPreferenceChangeListener
): DeferredRegistration {
    val unregister = { preferences.unregisterOnSharedPreferenceChangeListener(listener) }
    val registration = track(DeferredRegistration(unregister))
    try {
        preferences.registerOnSharedPreferenceChangeListener(listener)
        registration.didRegister()
        return registration
    } catch (error: Exception) {
        // A platform implementation can register the listener before throwing.
        runCatching(unregister)
        registration.close()
        release(registration)
        throw error
    }
}
