package android.content
import android.bluetooth.BluetoothManager
interface SharedPreferences {
    fun getString(key: String, default: String?): String?
    fun edit(): Editor = error("Read-only fixture preferences")

    interface Editor {
        fun putString(key: String, value: String): Editor
        fun remove(key: String): Editor
        fun apply()
    }
}
class ContentResolver(val bootCount: Int)
class Context(private val preferences: SharedPreferences, private val bluetooth: BluetoothManager,
              private val application: Context? = null, private val runtimePreferences: SharedPreferences? = null,
              bootCount: Int = -1) {
    companion object { const val MODE_PRIVATE=0; const val BLUETOOTH_SERVICE="bluetooth" }
    val applicationContext: Context get() = application ?: this
    val contentResolver: ContentResolver = application?.contentResolver ?: ContentResolver(bootCount)
    fun getSharedPreferences(name: String, mode: Int): SharedPreferences =
        if (name == "ble_popup_runtime") checkNotNull(runtimePreferences) else preferences
    fun getSystemService(name: String): Any = bluetooth
}
