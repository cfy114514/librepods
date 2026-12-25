package me.kavishdevar.librepods.core.devices

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AudioProfilesTest {
    private val actions = mutableListOf<String>()
    private fun request(action: String) = AudioProfiles.Request<String>(generation = 7, created = 100L) {
        actions += "$action $it"
    }

    @Test fun aLateProxyCannotOperateAfterLosingControlEvenBeforeTheGenerationChanges() {
        for (state in ConnectionState.entries - ConnectionState.CONNECTED) {
            request("connect").deliver("A2DP", state, 7, 4_200L)
            request("disable").deliver("HFP", state, 7, 4_200L)
        }
        assertTrue(actions.isEmpty())
    }

    @Test fun earRemovalStillDisconnectsAudioDuringAnActiveControlSession() {
        request("disconnect").deliver("HFP", ConnectionState.CONNECTED, 7, 100L)
        request("disconnect").deliver("A2DP", ConnectionState.CONNECTED, 7, 4_200L)
        request("connect").deliver("A2DP", ConnectionState.CONNECTED, 7, 8_100L)
        assertEquals(listOf("disconnect HFP", "disconnect A2DP", "connect A2DP"), actions)
    }

    @Test fun replacedOrExpiredActionsCannotAffectAnActiveSession() {
        request("connect").deliver("A2DP", ConnectionState.CONNECTED, 8, 4_200L)
        request("disconnect").deliver("HFP", ConnectionState.CONNECTED, 7, 8_101L)
        request("enable").deliver("A2DP", ConnectionState.CONNECTED, 7, 99L)
        assertTrue(actions.isEmpty())
    }
}
