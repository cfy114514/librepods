package me.kavishdevar.librepods.data

import me.kavishdevar.librepods.bluetooth.NativeAacp

internal enum class AirPodsNameProblem { EMPTY, TOO_LONG, INVALID }

internal fun airPodsNameProblem(name: String): AirPodsNameProblem? {
    if (name.isBlank()) return AirPodsNameProblem.EMPTY
    return when (NativeAacp.validateRename(name)) {
        NativeAacp.VALID_RENAME -> null
        NativeAacp.RENAME_TOO_LONG -> AirPodsNameProblem.TOO_LONG
        else -> AirPodsNameProblem.INVALID
    }
}
