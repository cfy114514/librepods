package me.kavishdevar.librepods.utils

import me.kavishdevar.librepods.core.bluetooth.MacAddress
import me.kavishdevar.librepods.core.devices.AppleSettings
import org.junit.Assert.*
import org.junit.Test

class AccessoryPlaybackTest {
    private val buds = AudioOwner(MacAddress("AA:BB:CC:DD:EE:00"), 1L)
    private val other = AudioOwner(MacAddress("AA:BB:CC:DD:EE:01"), 1L)
    private val settings = AppleSettings(conversationAwarenessVolume = 50f)
    private var route: AudioOwner? = buds
    private var now = 0L
    private var playing = true
    private var level = 10
    private var maximum = 15
    private val writes = mutableListOf<Int>()
    private val keys = mutableListOf<String>()
    private var allow = true

    private val audio = AccessoryPlayback(object : MediaOutput {
        override fun routedTo(owner: AudioOwner) = route == owner
        override fun playing() = playing
        override fun pause(): Boolean {
            if (!allow) return false
            keys += "pause"
            playing = false
            return true
        }
        override fun play() {
            keys += "play"
            playing = true
        }
        override fun volume() = level
        override fun maximum() = maximum
        override fun adjust(level: Int): Boolean {
            if (!allow) return false
            this@AccessoryPlaybackTest.level = level
            writes += level
            return true
        }
    }) { now }

    private fun drain() {
        repeat(32) {
            if (!audio.ramping) return
            audio.tick()
        }
        fail("fade did not settle")
    }

    @Test fun bothSpeechStagesUseTheOriginalVolume() {
        for (phase in listOf(1, 1, 2, 3, 8, 9)) {
            audio.conversation(buds, phase, settings)
            drain()
        }
        assertEquals((9 downTo 2).toList() + (3..10).toList(), writes)
        assertTrue(keys.isEmpty())
    }

    @Test fun speakingAgainDuringRestorationPreservesBaseline() {
        audio.conversation(buds, 1, settings)
        drain()
        audio.finish(buds)
        repeat(2) { audio.tick() }
        assertEquals(7, level)
        audio.conversation(buds, 2, settings)
        drain()
        assertEquals(2, level)
        audio.finish(buds)
        drain()
        assertEquals(10, level)
    }

    @Test fun absoluteModeNeverRaisesQuietOrMutedAudio() {
        val absolute = settings.copy(relativeConversationAwarenessVolumeEnabled = false)
        for (start in 0..7) {
            level = start
            audio.conversation(buds, 1, absolute)
            drain()
            audio.finish(buds)
            drain()
        }
        assertTrue(writes.isEmpty())
    }

    @Test fun volumeOverrideCancelsRemainingStepsAndRestoration() {
        audio.conversation(buds, 1, settings)
        audio.tick()
        level = 4
        drain()
        audio.conversation(buds, 2, settings)
        audio.finish(buds)
        drain()
        assertEquals(listOf(9), writes)
        assertEquals(4, level)
        audio.conversation(buds, 1, settings)
        drain()
        assertEquals(2, level)
    }

    @Test fun disconnectRestoresOnlyTheOwnedRouteAndDoesNotResume() {
        audio.conversation(buds, 2, settings)
        audio.tick()
        audio.release(other.address)
        assertTrue(audio.ramping)
        audio.release(buds.address)
        drain()
        assertEquals(10, level)
        audio.conversation(buds, 2, settings)
        audio.tick()
        route = other
        audio.release()
        drain()
        assertEquals(9, level)
        assertTrue(keys.isEmpty())
    }

    @Test fun staleAndUnrelatedReportsCannotChangePlayback() {
        audio.conversation(other, 1, settings)
        audio.removed(other)
        assertFalse(audio.ramping)
        audio.conversation(buds, 1, settings)
        audio.finish(other)
        drain()
        assertEquals(5, level)
        route = buds.copy(session = 2L)
        audio.finish(buds)
        drain()
        assertEquals(5, level)
        assertTrue(keys.isEmpty())
    }

    @Test fun manualPauseAndFailedDispatchNeverAuthorizePlay() {
        val pause = settings.copy(conversationAwarenessPauseMusicEnabled = true)
        for (wasPlaying in listOf(false, true)) {
            allow = false
            playing = wasPlaying
            audio.conversation(buds, 1, pause)
            audio.finish(buds)
            audio.removed(buds)
            audio.inserted(buds)
        }
        assertTrue(keys.isEmpty())
        assertTrue(writes.isEmpty())
    }

    @Test fun speechPausesOnceAndOnlyMatchingEndCanResume() {
        val pause = settings.copy(conversationAwarenessPauseMusicEnabled = true)
        audio.conversation(buds, 1, pause)
        audio.conversation(buds, 2, pause)
        audio.finish(other)
        assertFalse(playing)
        audio.finish(buds)
        audio.finish(buds)
        assertEquals(listOf("pause", "play"), keys)
        assertTrue(writes.isEmpty())
    }

    @Test fun takingOutAnEarbudWhileSpeakingDefersResumeUntilInsertion() {
        audio.conversation(buds, 1, settings.copy(conversationAwarenessPauseMusicEnabled = true))
        audio.removed(buds)
        audio.finish(buds)
        route = null
        audio.inserted(buds)
        route = other
        audio.routeReady(other)
        assertEquals(listOf("pause"), keys)
        route = buds
        audio.routeReady(buds)
        audio.routeReady(buds)
        assertEquals(listOf("pause", "play"), keys)
    }

    @Test fun newPlaybackExpiryAndSessionChangesInvalidateResume() {
        audio.removed(buds)
        audio.playbackStarted()
        audio.inserted(buds)
        assertFalse(playing)
        playing = true
        audio.removed(buds)
        route = null
        audio.inserted(buds)
        now += 8_001
        route = buds
        audio.routeReady(buds)
        assertFalse(playing)
        playing = true
        audio.removed(buds)
        now += 120_001
        audio.inserted(buds)
        assertFalse(playing)
        playing = true
        audio.removed(buds)
        val next = buds.copy(session = 3)
        route = next
        audio.inserted(next)
        assertFalse(playing)
        assertTrue(keys.all { it == "pause" })
    }

    @Test fun invalidPercentageAndFailedVolumeWriteCannotCauseARunawayRamp() {
        val invalid = settings.copy(conversationAwarenessVolume = 1000f, conversationAwarenessReducedVolume = -1f)
        audio.conversation(buds, 1, invalid)
        assertFalse(audio.ramping)
        audio.conversation(buds, 2, invalid)
        allow = false
        drain()
        assertEquals(10, level)
        assertTrue(writes.isEmpty())
    }
}
