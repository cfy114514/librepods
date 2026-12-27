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
    private val feedback = mutableListOf<Pair<AudioOwner, Boolean>>()
    private val keys = mutableListOf<String>()
    private var allow = true
    private var applyImmediately = true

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
        override fun volumeReadback(owner: AudioOwner, confirmed: Boolean) {
            feedback += owner to confirmed
        }
        override fun adjust(level: Int): Boolean {
            if (!allow) return false
            if (applyImmediately) this@AccessoryPlaybackTest.level = level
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

    @Test fun delayedVolumeReadbackWaitsWithoutReissuingTheStep() {
        applyImmediately = false
        audio.conversation(buds, 1, settings)
        audio.tick()
        repeat(4) {
            now += 40
            audio.tick()
            assertEquals(listOf(9), writes)
        }
        level = 9
        applyImmediately = true
        now += 40
        drain()
        assertEquals(listOf(9, 8, 7, 6, 5), writes)
        assertEquals(List(5) { buds to true }, feedback)
        audio.finish(buds)
        drain()
        assertEquals(10, level)
    }

    @Test fun aShortPhraseCanEndBeforeTheFirstVolumeChangeBecomesVisible() {
        applyImmediately = false
        audio.conversation(buds, 1, settings)
        audio.tick()
        audio.conversation(buds, 2, settings)
        audio.conversation(buds, 3, settings)
        now += 80
        audio.tick()
        assertEquals(listOf(9), writes)
        applyImmediately = true
        level = 9
        drain()
        assertEquals(listOf(9, 10), writes)
        assertEquals(listOf(buds to true, buds to true), feedback)
        assertEquals(10, level)
    }

    @Test fun pendingReadbackCannotClaimTheSpeakerOrAnotherPair() {
        applyImmediately = false
        audio.conversation(buds, 1, settings)
        audio.tick()
        route = other
        level = 9
        drain()
        route = buds
        audio.finish(buds)
        drain()
        assertEquals(listOf(9), writes)
        assertTrue(feedback.isEmpty())
    }

    @Test fun singleStepWaitsForConfirmationToo() {
        applyImmediately = false
        level = 2
        audio.conversation(buds, 1, settings)
        audio.tick()
        assertTrue(audio.ramping)
        now += 320
        audio.tick()
        assertFalse(audio.ramping)
        audio.finish(buds)
        assertEquals(listOf(1), writes)
        assertEquals(2, level)
        assertEquals(listOf(buds to false), feedback)
    }

    @Test fun anIgnoredChangeIsNotRetriedUntilAnotherConversation() {
        applyImmediately = false
        audio.conversation(buds, 1, settings)
        audio.tick()
        now += 239
        audio.tick()
        assertTrue(feedback.isEmpty())
        now++
        audio.tick()
        audio.conversation(buds, 2, settings)
        drain()
        audio.finish(buds)
        drain()
        assertEquals(listOf(9), writes)
        assertEquals(listOf(buds to false), feedback)
        applyImmediately = true
        audio.conversation(buds, 1, settings)
        drain()
        assertEquals(5, level)
        assertEquals(buds to true, feedback.last())
    }

    @Test fun manualInputIsNeverReportedAsAnIgnoredChange() {
        applyImmediately = false
        audio.conversation(buds, 1, settings)
        audio.tick()
        level = 12
        now += 250
        drain()
        audio.finish(buds)
        audio.conversation(buds, 1, settings)
        audio.tick()
        audio.volumeSelected(buds)
        now += 250
        drain()
        assertTrue(feedback.isEmpty())
        assertEquals(listOf(9, 11), writes)
    }

    @Test fun ignoredRestoreDoesNotReissueOrIncreaseTheVolume() {
        audio.conversation(buds, 1, settings)
        drain()
        assertEquals(5, level)
        applyImmediately = false
        audio.finish(buds)
        audio.tick()
        now += 500
        drain()
        audio.finish(buds)
        drain()
        assertEquals(5, level)
        assertEquals(listOf(9, 8, 7, 6, 5, 6), writes)
        assertEquals(buds to false, feedback.last())
    }

    @Test fun missingSpeechEndCanBeRestoredOnceWithoutAPlayKey() {
        audio.conversation(buds, 1, settings)
        assertNull(audio.volumeRestore.value)
        audio.tick()
        assertNull(audio.volumeRestore.value)
        drain()
        val request = requireNotNull(audio.volumeRestore.value)
        assertEquals(buds, request.owner)
        assertTrue(audio.restoreVolume(request))
        assertNull(audio.volumeRestore.value)
        assertFalse(audio.restoreVolume(request))
        audio.conversation(buds, 2, settings)
        drain()
        assertEquals(10, level)
        assertTrue(keys.isEmpty())
        assertNull(audio.volumeRestore.value)
        audio.finish(buds)
        audio.conversation(buds, 1, settings)
        drain()
        assertEquals(5, level)
        assertFalse(audio.restoreVolume(request))
        assertNotNull(audio.volumeRestore.value)
    }

    @Test fun aVolumeScaleChangeMidFadeCannotReuseThePreviousStepSize() {
        level = 100
        maximum = 150
        audio.conversation(buds, 1, settings)
        audio.tick()
        maximum = 100
        drain()
        assertEquals(1, writes.size)
        assertNull(audio.volumeRestore.value)
        audio.finish(buds)
        drain()
        assertEquals(1, writes.size)
    }

    @Test fun aSmallerScaleDuringRestoreNeverReceivesTheOldTarget() {
        audio.conversation(buds, 1, settings)
        drain()
        assertTrue(audio.restoreVolume(requireNotNull(audio.volumeRestore.value)))
        audio.tick()
        maximum = 6
        drain()
        assertEquals(6, level)
        assertEquals(listOf(9, 8, 7, 6, 5, 6), writes)
        assertTrue(keys.isEmpty())
    }

    @Test fun noRestoreButtonWithoutALoweredConfirmedVolume() {
        val quiet = settings.copy(relativeConversationAwarenessVolumeEnabled = false)
        level = 2
        audio.conversation(buds, 1, quiet)
        drain()
        assertNull(audio.volumeRestore.value)
        audio.finish(buds)
        level = 10
        audio.conversation(buds, 1, settings.copy(conversationAwarenessPauseMusicEnabled = true))
        assertNull(audio.volumeRestore.value)
        audio.finish(buds)
        applyImmediately = false
        audio.conversation(buds, 1, settings)
        audio.tick()
        assertNull(audio.volumeRestore.value)
        now += 800
        drain()
        assertNull(audio.volumeRestore.value)
    }

    @Test fun previousRestoreCannotOperateAfterRouteVolumeOrScaleChanges() {
        val changes = listOf<() -> Unit>(
            { route = other }, { route = null }, { route = buds.copy(session = 2) },
            { level = 7 }, { maximum = 100 }, { audio.volumeSelected(buds) }
        )
        for (change in changes) {
            route = buds
            level = 10
            maximum = 15
            audio.conversation(buds, 1, settings)
            drain()
            val request = requireNotNull(audio.volumeRestore.value)
            change()
            writes.clear()
            assertFalse(audio.restoreVolume(request))
            route = buds
            audio.finish(buds)
            drain()
            assertTrue(writes.isEmpty())
            assertNull(audio.volumeRestore.value)
        }
    }

    @Test fun endingChangingOrDisconnectingRetiresRestoreEvenOnSamePair() {
        audio.conversation(buds, 1, settings)
        drain()
        val first = requireNotNull(audio.volumeRestore.value)
        audio.conversation(buds, 2, settings)
        drain()
        assertFalse(audio.restoreVolume(first))
        val second = requireNotNull(audio.volumeRestore.value)
        audio.finish(buds)
        assertFalse(audio.restoreVolume(second))
        drain()
        audio.conversation(buds, 2, settings)
        drain()
        val third = requireNotNull(audio.volumeRestore.value)
        audio.release(buds.address)
        audio.conversation(buds, 2, settings)
        drain()
        assertFalse(audio.restoreVolume(third))
        assertEquals(2, level)
    }

    @Test fun stoppedSpeakingCanBeTheLastReportWithoutAnyNoiseControlChange() {
        for (speech in listOf(1, 2)) {
            audio.conversation(buds, speech, settings)
            drain()
            assertTrue(level < 10)
            audio.conversation(buds, 3, settings)
            drain()
            assertEquals(10, level)
        }
        assertTrue(keys.isEmpty())
    }

    @Test fun stoppedSpeakingCannotInitiateAPauseAndOnlyReleasesAnExistingOne() {
        val pause = settings.copy(conversationAwarenessPauseMusicEnabled = true)
        audio.conversation(buds, 3, pause)
        assertTrue(keys.isEmpty())
        audio.conversation(buds, 2, pause)
        assertEquals(listOf("pause"), keys)
        audio.conversation(buds, 3, pause)
        assertEquals(listOf("pause", "play"), keys)
        audio.conversation(buds, 3, pause)
        audio.conversation(buds, 9, pause)
        assertEquals(listOf("pause", "play"), keys)
    }

    @Test fun endingAfterManualVolumeChangeOrRouteChangeNeverRaisesVolume() {
        audio.conversation(buds, 1, settings)
        drain()
        level = 4
        audio.conversation(buds, 3, settings)
        drain()
        assertEquals(4, level)
        audio.conversation(buds, 2, settings)
        drain()
        val ducked = level
        route = other
        audio.conversation(buds, 3, settings)
        drain()
        assertEquals(ducked, level)
        route = buds
        audio.conversation(buds, 9, settings)
        drain()
        assertEquals(ducked, level)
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

    @Test fun highResolutionVolumeUsesABoundedNumberOfWritesInEachDirection() {
        maximum = 150
        level = 150
        val checkpoints = mutableListOf<Int>()
        for (phase in listOf(2, 7)) {
            audio.conversation(buds, phase, settings)
            val start = writes.size
            repeat(160) { if (audio.ramping) audio.tick() }
            checkpoints += writes.size - start
            assertEquals(if (phase == 2) 30 else 150, level)
            assertFalse(audio.ramping)
        }
        assertEquals(listOf(12, 12), checkpoints)
    }

    @Test fun eachFadeConvergesWithoutOvershootAcrossMediaScales() {
        fun fadeTo(phase: Int, preferences: AppleSettings, target: Int) {
            val initial = level
            writes.clear()
            audio.conversation(buds, phase, preferences)
            drain()
            assertEquals(target, level)
            assertTrue(writes.size <= 12)
            var last = initial
            for (step in writes) {
                assertTrue(if (initial > target) step in target until last else step in last + 1..target)
                last = step
            }
        }
        for (scale in listOf(7, 15, 25, 100, 150, 255, 1000)) {
            maximum = scale
            for (relative in listOf(true, false)) {
                for (percent in listOf(0, 1, 20, 43, 90, 99, 100)) {
                    val prefs = settings.copy(
                        relativeConversationAwarenessVolumeEnabled = relative,
                        conversationAwarenessVolume = percent.toFloat()
                    )
                    for (start in 0..scale) {
                        level = start
                        val target = (if (relative) start else scale) * percent / 100
                        fadeTo(1, prefs, minOf(start, target))
                        fadeTo(8, prefs, start)
                    }
                }
            }
        }
        assertTrue(keys.isEmpty())
    }

    @Test fun speechDuringReconnectionCanOnlyUseTheOriginalInsertionWindow() {
        val pause = settings.copy(conversationAwarenessPauseMusicEnabled = true)
        audio.removed(buds)
        route = null
        audio.inserted(buds)
        assertEquals(buds, audio.awaitingRoute)
        audio.conversation(buds, 2, pause)
        assertNull(audio.awaitingRoute)
        now += 7_500
        audio.finish(buds)
        assertEquals(buds, audio.awaitingRoute)
        now += 501
        route = buds
        audio.routeReady(buds)
        assertNull(audio.awaitingRoute)
        assertEquals(listOf("pause"), keys)
    }

    @Test fun reinsertionDoesNotResumeThroughAnOngoingSpeechPause() {
        val pause = settings.copy(conversationAwarenessPauseMusicEnabled = true)
        audio.conversation(buds, 1, pause)
        audio.removed(buds)
        audio.inserted(buds)
        audio.routeReady(buds)
        assertEquals(listOf("pause"), keys)
        audio.finish(buds)
        assertEquals(listOf("pause", "play"), keys)
    }

    @Test fun speechCanStartAfterAnEarPauseWithoutStealingItsResume() {
        val pause = settings.copy(conversationAwarenessPauseMusicEnabled = true)
        audio.removed(buds)
        audio.conversation(buds, 2, pause)
        audio.inserted(buds)
        assertEquals(listOf("pause"), keys)
        audio.conversation(buds, 6, pause)
        audio.conversation(buds, 8, pause)
        assertEquals(listOf("pause", "play"), keys)
    }

    @Test fun manualPlayDuringSpeechSurvivesSubsequentPhases() {
        val pause = settings.copy(conversationAwarenessPauseMusicEnabled = true)
        audio.conversation(buds, 1, pause)
        playing = true
        audio.playbackStarted()
        audio.conversation(buds, 2, pause)
        audio.conversation(buds, 3, pause)
        audio.finish(buds)
        assertTrue(playing)
        assertEquals(listOf("pause"), keys)
        audio.conversation(buds, 1, pause)
        assertEquals(listOf("pause", "pause"), keys)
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

    @Test fun anExplicitVolumeRequestOverridesEvenBeforeAndroidChangesTheLevel() {
        audio.conversation(buds, 1, settings)
        audio.tick()
        audio.volumeSelected(other)
        assertTrue(audio.ramping)
        audio.volumeSelected(buds)
        assertFalse(audio.ramping)
        audio.conversation(buds, 2, settings)
        audio.finish(buds)
        drain()
        assertEquals(listOf(9), writes)
    }

    @Test fun loweringVolumeWithAStemDuringSpeechPreventsAnyLaterRestore() {
        audio.conversation(buds, 1, settings)
        audio.tick()
        level -= 1
        audio.volumeSelected(buds)
        drain()
        audio.conversation(buds, 2, settings)
        audio.conversation(buds, 8, settings)
        drain()
        assertEquals(8, level)
        assertEquals(listOf(9), writes)
    }

    @Test fun disablingAutomaticEarDetectionCancelsOnlyTheInsertion() {
        audio.conversation(buds, 1, settings)
        audio.stopEarDetection(buds)
        drain()
        assertEquals(5, level)
        audio.finish(buds)
        drain()
        assertEquals(10, level)

        val pause = settings.copy(conversationAwarenessPauseMusicEnabled = true)
        audio.conversation(buds, 2, pause)
        audio.stopEarDetection(buds)
        audio.finish(buds)
        assertEquals(listOf("pause", "play"), keys)

        audio.removed(buds)
        route = null
        audio.inserted(buds)
        audio.stopEarDetection(other)
        assertEquals(buds, audio.awaitingRoute)
        audio.stopEarDetection(buds)
        route = buds
        audio.routeReady(buds)
        assertNull(audio.awaitingRoute)
        assertEquals(listOf("pause", "play", "pause"), keys)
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
