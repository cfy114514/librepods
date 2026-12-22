package me.kavishdevar.librepods.data
import me.kavishdevar.librepods.core.devices.BaseCapability as Capability

import org.junit.Assert.*
import org.junit.Test

class ScenePresetsTest {
    private val allCapabilities = Capability.entries.toSet()

    @Test fun unsupportedModelsHaveNoSceneControls() {
        assertTrue(scenePresetPlans(emptySet(), true).isEmpty())
        assertTrue(scenePresetPlans(setOf(Capability.ADAPTIVE_VOLUME), true).isEmpty())
    }

    @Test fun adaptivePresetIsHiddenOnModelsWithOnlyBasicListeningModes() {
        val plans = scenePresetPlans(setOf(Capability.LISTENING_MODE), true)
        assertFalse(plans.any { it.id == ScenePresetId.BALANCED_FOCUS })
        assertTrue(plans.all { it.settings.single().setting == SceneSetting.LISTENING_MODE })
        assertTrue(plans.all { it.omitted.values.all { reason -> reason == SceneOmission.MODEL_UNSUPPORTED } })
        assertEquals(SceneGroup.entries.toSet(), plans.map { it.group }.toSet())
    }

    @Test fun premiumOnlySettingsAreOmittedWithReasonsEvenWhenTurningThemOff() {
        scenePresetPlans(allCapabilities, false).forEach { plan ->
            assertEquals(listOf(SceneSetting.LISTENING_MODE), plan.settings.map { it.setting })
            assertEquals(mapOf(SceneSetting.CONVERSATION_AWARENESS to SceneOmission.PREMIUM_REQUIRED,
                SceneSetting.PERSONALIZED_VOLUME to SceneOmission.PREMIUM_REQUIRED), plan.omitted)
        }
    }

    @Test fun fullySupportedPresetsKeepTheirExactValuesAndCommandOrder() {
        val plans = scenePresetPlans(allCapabilities, true)
        assertEquals(listOf(
            Triple(ScenePresetId.DEEP_FOCUS, SceneGroup.FOCUS, listOf(2, 2, 2)),
            Triple(ScenePresetId.BALANCED_FOCUS, SceneGroup.FOCUS, listOf(4, 2, 2)),
            Triple(ScenePresetId.QUIET_JOURNEY, SceneGroup.TRAVEL, listOf(2, 2, 1)),
            Triple(ScenePresetId.AWARE_JOURNEY, SceneGroup.TRAVEL, listOf(3, 1, 1)),
            Triple(ScenePresetId.TALK_NEARBY, SceneGroup.CONVERSATION, listOf(3, 1, 2))
        ), plans.map { Triple(it.id, it.group, it.settings.map(SceneValue::value)) })
        plans.forEach { plan ->
            assertEquals(SceneSetting.entries, plan.settings.map(SceneValue::setting))
            assertTrue(plan.omitted.isEmpty())
            plan.settings.forEach { assertTrue(sceneSettingSupported(it, allCapabilities, true)) }
        }
    }

    @Test fun mixedCapabilitiesDistinguishModelAndPremiumOmissionsPerSetting() {
        val listening = SceneSetting.LISTENING_MODE
        val optionalSettings = listOf(SceneSetting.CONVERSATION_AWARENESS, SceneSetting.PERSONALIZED_VOLUME)
        for (supported in optionalSettings) {
            val capabilities = setOf(Capability.LISTENING_MODE, Capability.ADAPTIVE_AUDIO,
                Capability.HRM, supported.capability)
            val locked = scenePresetPlans(capabilities, premium = false)
            assertEquals(ScenePresetId.entries, locked.map(ScenePresetPlan::id))
            locked.forEach { plan ->
                assertEquals(listOf(listening), plan.settings.map(SceneValue::setting))
                assertEquals(optionalSettings, plan.omitted.keys.toList())
                assertEquals(optionalSettings.map {
                    if (it == supported) SceneOmission.PREMIUM_REQUIRED else SceneOmission.MODEL_UNSUPPORTED
                }, plan.omitted.values.toList())
            }

            val entitled = scenePresetPlans(capabilities, premium = true)
            assertEquals(ScenePresetId.entries, entitled.map(ScenePresetPlan::id))
            val unsupported = optionalSettings.single { it != supported }
            entitled.forEach { plan ->
                assertEquals(listOf(listening, supported), plan.settings.map(SceneValue::setting))
                assertEquals(mapOf(unsupported to SceneOmission.MODEL_UNSUPPORTED), plan.omitted)
            }
        }
    }

    @Test fun gatesAreRecheckedForIndividualPendingCommands() {
        val mode = SceneValue(SceneSetting.LISTENING_MODE, 4)
        assertFalse(sceneSettingSupported(mode, setOf(Capability.LISTENING_MODE), true))
        assertFalse(sceneSettingSupported(SceneValue(SceneSetting.CONVERSATION_AWARENESS, 1), allCapabilities, false))
        assertFalse(sceneSettingSupported(SceneValue(SceneSetting.PERSONALIZED_VOLUME, 3), allCapabilities, true))
        assertFalse(sceneSettingSupported(SceneValue(SceneSetting.LISTENING_MODE, 0), allCapabilities, true))
        assertTrue(sceneSettingSupported(SceneValue(SceneSetting.CONVERSATION_AWARENESS, 2),
            setOf(Capability.CONVERSATION_AWARENESS), true))
        for (setting in SceneSetting.entries) {
            for (invalid in listOf(-254, 258, Int.MIN_VALUE, Int.MAX_VALUE)) {
                assertFalse(sceneSettingSupported(SceneValue(setting, invalid), allCapabilities, true))
            }
        }
    }
}
