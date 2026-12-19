package me.kavishdevar.librepods.data

import android.annotation.SuppressLint
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.SharedPreferences
import java.io.Closeable
import me.kavishdevar.librepods.bluetooth.BluetoothConnectionManager

/** Read live transport state when handling an update. A disconnect may describe a retired socket. */
internal object AirPodsStatusUpdates {
    val connected: Boolean get() = BluetoothConnectionManager.aacpSocket?.isConnected == true

    private val modePreferences = setOf(
        "off_listening_mode", "off_listening_mode_address", "airpods_model_number", "airpods_model_address", "mac_address"
    )

    fun observeModeOptions(preferences: SharedPreferences, active: () -> Boolean = { true }, onChange: (String) -> Unit): Closeable {
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (active() && key != null && key in modePreferences) onChange(key)
        }
        preferences.registerOnSharedPreferenceChangeListener(listener)
        return Closeable { preferences.unregisterOnSharedPreferenceChangeListener(listener) }
    }

    fun observeMode(context: Context, active: () -> Boolean, onMode: (Intent) -> Unit) =
        BroadcastUpdates(context, listOf(AirPodsNotifications.ANC_DATA), active = active, onUpdate = onMode).register()

    fun observeConnection(context: Context, active: () -> Boolean, onChange: (String) -> Unit) =
        BroadcastUpdates(context, listOf(AirPodsNotifications.AIRPODS_CONNECTED, AirPodsNotifications.AIRPODS_DISCONNECTED),
            active = active) { intent -> intent.action?.let(onChange) }.register()
}

/** Some owners must retain the receiver even when the platform rejects registration. */
internal class BroadcastUpdates(
    private val owner: Context, private val actions: Collection<String>, private val flags: Int? = Context.RECEIVER_NOT_EXPORTED,
    private val active: () -> Boolean = { true }, private val onUpdate: (Intent) -> Unit
) : BroadcastReceiver(), Closeable {
    override fun onReceive(context: Context?, intent: Intent?) {
        if (active() && intent != null && intent.action in actions) onUpdate(intent)
    }

    @SuppressLint("UnspecifiedRegisterReceiverFlag")
    fun register(): BroadcastUpdates = apply {
        val filter = IntentFilter().apply { actions.forEach(::addAction) }
        if (flags == null) owner.registerReceiver(this, filter) else owner.registerReceiver(this, filter, flags)
    }

    override fun close() = owner.unregisterReceiver(this)
}
