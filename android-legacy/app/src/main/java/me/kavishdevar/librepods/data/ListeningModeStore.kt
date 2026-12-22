package me.kavishdevar.librepods.data

import android.content.Context
import android.content.SharedPreferences

internal const val OFF_LISTENING_MODE_OWNER = "off_listening_mode_address"

internal fun cachedOffListeningMode(values: Map<String, *>, deviceValue: ByteArray? = null): Boolean =
    resolveListeningModes(values, null, null, deviceValue) and NativeListeningModes.OFF_ALLOWED != 0

internal fun saveOffListeningMode(prefs: SharedPreferences, address: String, enabled: Boolean): Boolean {
    val owner = batteryHistoryIdentity(address) ?: return false
    if (owner != batteryHistoryIdentity(prefs.getString("mac_address", "") ?: "")) return false
    prefs.edit().putString(OFF_LISTENING_MODE_OWNER, owner).putBoolean("off_listening_mode", enabled).apply()
    return true
}

internal fun cachedListeningModes(context: Context, allowOff: Boolean? = null): List<Int> {
    return cachedListeningModes(context.getSharedPreferences("settings", Context.MODE_PRIVATE).all, allowOff)
}

internal fun cachedListeningModes(
    values: Map<String, *>, allowOff: Boolean? = null, deviceValue: ByteArray? = null,
): List<Int> {
    val capabilities = (values["airpods_model_number"] as? String)?.let(AirPodsModels::getModelByModelNumber)?.capabilities
    if (capabilities == null || Capability.LISTENING_MODE !in capabilities) return emptyList()
    val resolution = resolveListeningModes(values, capabilities, allowOff, deviceValue)
    var modes = resolution and 0xffff
    if (modes == 0) return emptyList()
    val ordered = ArrayList<Int>(4)
    while (modes != 0) {
        ordered.add(modes and 0xf)
        modes = modes ushr 4
    }
    return ordered
}

private fun resolveListeningModes(
    values: Map<String, *>, capabilities: Set<Capability>?, allowOff: Boolean?, deviceValue: ByteArray?,
): Int {
    fun address(key: String) = (values[key] as? String)?.trim()?.takeIf { it.length == 17 }
    val modelOwner = if (capabilities != null) address("airpods_model_address") ?: return 0 else null
    val offOwner = if (allowOff == null && deviceValue?.isNotEmpty() != true &&
        (values["off_listening_mode"] as? Boolean) == false) address(OFF_LISTENING_MODE_OWNER) else null
    val selected = if (modelOwner != null || offOwner != null) address("mac_address") else null
    if (selected == null) {
        return if (allowOff ?: isOffListeningModeAllowed(deviceValue, true)) NativeListeningModes.OFF_ALLOWED else 0
    }
    val flags = (if (capabilities != null) NativeListeningModes.SUPPORTS_LISTENING else 0) or
        (if (capabilities?.contains(Capability.ADAPTIVE_AUDIO) == true) NativeListeningModes.SUPPORTS_ADAPTIVE else 0)
    val overrideOff = when (allowOff) {
        null -> -1
        false -> 0
        true -> 1
    }
    val deviceByte = deviceValue?.firstOrNull()?.toUByte()?.toInt() ?: -1
    return NativeListeningModes.resolveOwned(selected, modelOwner, offOwner, overrideOff, deviceByte, flags)
}
