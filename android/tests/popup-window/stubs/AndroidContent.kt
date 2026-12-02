package android.content

import android.content.res.Resources
import android.view.LayoutInflater
import android.view.WindowManager

abstract class BroadcastReceiver {
    abstract fun onReceive(context: Context?, intent: Intent?)
}
class Intent(var action: String? = null) {
    var data: ArrayList<*>? = null
    @Suppress("UNCHECKED_CAST")
    fun <T> getParcelableArrayListExtra(key: String): ArrayList<T>? = data as ArrayList<T>?
    fun <T> getParcelableArrayListExtra(key: String, type: Class<T>): ArrayList<T>? = getParcelableArrayListExtra(key)
}
class IntentFilter {
    val registeredActions = mutableSetOf<String>()
    fun addAction(action: String) { registeredActions += action }
}
interface SharedPreferences {
    fun interface OnSharedPreferenceChangeListener {
        fun onSharedPreferenceChanged(preferences: SharedPreferences, key: String?)
    }
    fun registerOnSharedPreferenceChangeListener(listener: OnSharedPreferenceChangeListener)
    fun unregisterOnSharedPreferenceChangeListener(listener: OnSharedPreferenceChangeListener)
}
open class Context {
    val resources = Resources()
    val windowManager = WindowManager()
    val inflater = LayoutInflater(this)
    data class Registration(val filter: IntentFilter, val flags: Int?)
    val receivers = linkedMapOf<BroadcastReceiver, Registration>()
    var rejectRegistration = false
    var failAfterRegistration = false
    var unregisterCalls = 0
    open fun getSystemService(name: String): Any = when (name) {
        LAYOUT_INFLATER_SERVICE -> inflater
        WINDOW_SERVICE -> windowManager
        else -> error("Unexpected service $name")
    }
    fun registerReceiver(receiver: BroadcastReceiver, filter: IntentFilter): Intent? =
        register(receiver, filter, null)
    fun registerReceiver(receiver: BroadcastReceiver, filter: IntentFilter, flags: Int): Intent? =
        register(receiver, filter, flags)
    private fun register(receiver: BroadcastReceiver, filter: IntentFilter, flags: Int?): Intent? {
        if (rejectRegistration) throw SecurityException("Registration denied")
        check(receivers.putIfAbsent(receiver, Registration(filter, flags)) == null)
        if (failAfterRegistration) throw SecurityException("Partial registration failed")
        return null
    }
    fun unregisterReceiver(receiver: BroadcastReceiver) {
        unregisterCalls++
        check(receivers.remove(receiver) != null) { "Receiver not registered with this Context" }
    }
    fun broadcast(intent: Intent): Int {
        val targets = receivers.filterValues { intent.action in it.filter.registeredActions }.keys
        targets.forEach { it.onReceive(this, intent) }
        return targets.size
    }
    companion object {
        const val LAYOUT_INFLATER_SERVICE = "inflater"
        const val WINDOW_SERVICE = "window"
        const val RECEIVER_EXPORTED = 2
        const val RECEIVER_NOT_EXPORTED = 4
    }
}
