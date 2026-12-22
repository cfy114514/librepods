package me.kavishdevar.librepods.data

import me.kavishdevar.librepods.core.bluetooth.aacp.types.ControlCommandIdentifier as ControlCommandIdentifiers
import me.kavishdevar.librepods.core.devices.BaseCapability as Capability

private fun availableListeningModes(capabilities: Set<Capability>, allowOff: Boolean) = buildList {
    if (Capability.LISTENING_MODE !in capabilities) return@buildList
    if (allowOff) add(1)
    add(2)
    add(3)
    if (Capability.ADAPTIVE_AUDIO in capabilities) add(4)
}

enum class SceneGroup { FOCUS, TRAVEL, CONVERSATION }
enum class ScenePresetId { DEEP_FOCUS, BALANCED_FOCUS, QUIET_JOURNEY, AWARE_JOURNEY, TALK_NEARBY }
enum class SceneSetting(internal val identifier: ControlCommandIdentifiers, internal val capability: Capability) {
    LISTENING_MODE(ControlCommandIdentifiers.LISTENING_MODE, Capability.LISTENING_MODE),
    CONVERSATION_AWARENESS(ControlCommandIdentifiers.CONVERSATION_DETECT_CONFIG, Capability.CONVERSATION_AWARENESS),
    PERSONALIZED_VOLUME(ControlCommandIdentifiers.ADAPTIVE_VOLUME_CONFIG, Capability.ADAPTIVE_VOLUME)
}
data class SceneValue(val setting: SceneSetting, val value: Int)
enum class SceneOmission { MODEL_UNSUPPORTED, PREMIUM_REQUIRED }

data class ScenePresetPlan(
    val id: ScenePresetId,
    val group: SceneGroup,
    val settings: List<SceneValue>,
    val omitted: Map<SceneSetting, SceneOmission>
)

/** Only existing controls and their existing entitlement rules are composed into presets. */
internal fun sceneSettingSupported(value: SceneValue, capabilities: Set<Capability>, premium: Boolean): Boolean =
    when (value.setting) {
        SceneSetting.LISTENING_MODE -> value.value in availableListeningModes(capabilities, allowOff = false)
        SceneSetting.CONVERSATION_AWARENESS, SceneSetting.PERSONALIZED_VOLUME ->
            premium && value.setting.capability in capabilities && value.value in 1..2
    }

fun scenePresetPlans(capabilities: Set<Capability>, premium: Boolean): List<ScenePresetPlan> {
    val modes = availableListeningModes(capabilities, allowOff = false)
    if (modes.isEmpty()) return emptyList()
    val modeMask = modes.fold(0) { mask, mode -> mask or (1 shl mode) }
    val rows = NativeScenePresets.compose(
        modeMask, Capability.CONVERSATION_AWARENESS in capabilities, Capability.ADAPTIVE_VOLUME in capabilities, premium
    )
    val width = 2 + SceneSetting.entries.size
    return List(rows.size / width) { row ->
        val start = row * width
        val settings = ArrayList<SceneValue>(SceneSetting.entries.size)
        val omitted = linkedMapOf<SceneSetting, SceneOmission>()
        for (setting in SceneSetting.entries) {
            when (val field = rows[start + 2 + setting.ordinal]) {
                NativeScenePresets.MODEL_UNSUPPORTED -> omitted[setting] = SceneOmission.MODEL_UNSUPPORTED
                NativeScenePresets.PREMIUM_REQUIRED -> omitted[setting] = SceneOmission.PREMIUM_REQUIRED
                else -> settings.add(SceneValue(setting, field))
            }
        }
        ScenePresetPlan(ScenePresetId.entries[rows[start]], SceneGroup.entries[rows[start + 1]], settings, omitted)
    }
}

private object NativeScenePresets {
    init { System.loadLibrary("librepods_core") }

    const val MODEL_UNSUPPORTED = -1
    const val PREMIUM_REQUIRED = -2

    /** Each row starts with the preset and group ordinals, then one value or omission per setting. */
    external fun compose(modeMask: Int, conversationSupported: Boolean, volumeSupported: Boolean, premium: Boolean): IntArray
}
