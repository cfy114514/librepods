package me.kavishdevar.librepods.core.devices

import kotlinx.serialization.Serializable
import kotlinx.serialization.Transient
import me.kavishdevar.librepods.core.data.apple.DeviceColor

@Serializable
data class AppleMetadata(
    override val name: String = "",

    val model: AirPodsModel = AirPodsModel.UNKNOWN,
    val modelName: String = "",
    val modelNumber: String = "",
    val manufacturer: String = "",

    val serialNumber: String = "",
    val leftSerialNumber: String = "",
    val rightSerialNumber: String = "",

    val version1: String = "",
    val version2: String = "",
    val version3: String = "",

    val hardwareRevision: String = "",
    val updaterIdentifier: String = "",

    val color: DeviceColor = DeviceColor.Unknown
): DeviceMetadata {
    // Keep the exact device fields for storage and startup profile matching.
    @Transient val firmwareVersion: String? = firmwareLabel(version3)
    @Transient val firmwareMajor: Int? = firmwareVersion?.takeWhile { it in '0'..'9' }?.toIntOrNull()

    override val iconName: String
        get() = AirPodsSpecs.getSpec(model).genericIconName
}

private val namedBuild = Regex("""(?:[1-9]|1[0-5])(?:[A-Z][1-9][0-9]{0,2}[a-z]?|(?:\.[0-9]{1,3}){2})""")

/** The last information field can contain a build name or its decimal wire value. */
private fun firmwareLabel(raw: String): String? {
    val value = raw.trim()
    if (value.length !in 3..10 || value.first() !in '1'..'9') return null
    if (value.any { it !in '0'..'9' }) {
        return value.takeIf { namedBuild.matches(it) }
    }
    if (value.length !in 7..8) return null
    val packed = value.toInt()
    // 0x90_15C_0 = 9A348, 0x90_124_5 = 9A292e. Keep unrecognized
    // records raw rather than using a partial number to select a service.
    val major = packed ushr 20
    val branch = (packed ushr 16) and 0xf
    val build = (packed ushr 4) and 0xfff
    val suffix = packed and 0xf
    if (major !in 1..15 || build !in 1..999) return null
    return buildString {
        append(major)
        append('A' + branch)
        append(build)
        if (suffix != 0) append('a' + (suffix - 1))
    }
}
