package me.kavishdevar.librepods.data

// Preserve the documented one-byte size followed by 00; do not invent a larger wire format.
internal const val MAX_AIRPODS_NAME_BYTES = 255
internal enum class AirPodsNameProblem { EMPTY, TOO_LONG, INVALID }

internal fun airPodsNameProblem(name: String): AirPodsNameProblem? {
    if (name.isBlank()) return AirPodsNameProblem.EMPTY
    if (name.length > MAX_AIRPODS_NAME_BYTES) return AirPodsNameProblem.TOO_LONG
    var index = 0
    var byteCount = 0
    while (index < name.length) {
        val value = name[index]
        if (value == '\u0000' || Character.isLowSurrogate(value)) return AirPodsNameProblem.INVALID
        if (Character.isHighSurrogate(value)) {
            if (index + 1 == name.length || !Character.isLowSurrogate(name[index + 1])) return AirPodsNameProblem.INVALID
            index++
            byteCount += 4
        } else {
            byteCount += when {
                value.code < 0x80 -> 1
                value.code < 0x800 -> 2
                else -> 3
            }
        }
        index++
    }
    return if (byteCount > MAX_AIRPODS_NAME_BYTES) AirPodsNameProblem.TOO_LONG else null
}
