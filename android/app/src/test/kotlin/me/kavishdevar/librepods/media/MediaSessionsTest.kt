package me.kavishdevar.librepods.media

import org.junit.Assert.*
import org.junit.Test

class MediaSessionsTest {
    private val sessions = MediaSessions("our.app")
    private val profile = MediaCurve.flat.setLevel(0, -10)
    private val playing = MediaPlayback(routed = true, interrupted = false, playing = true)
    private val calls = mutableListOf<String>()
    private var control = true
    private var fail = false
    private var creates = 0
    private val engine = MediaEngine { id, _ ->
        creates++
        if (fail) throw UnsupportedOperationException()
        calls += "create $id"
        object : MediaEffect {
            override fun controlled() = control
            override fun update(curve: MediaCurve) {
                calls += "update $id"
                if (fail) throw IllegalStateException()
            }
            override fun release() { calls += "release $id" }
        }
    }

    private fun apply(audio: MediaPlayback = playing, curve: MediaCurve = profile) =
        engine.evaluate(audio, sessions.player, curve)

    @Test fun positiveSessionAndOneEligibleExternalPlayerAreRequired() {
        for (id in listOf(Int.MIN_VALUE, -1, 0)) assertFalse(sessions.announce(id, "other", null, true))
        for (name in listOf(null, "", "  ", "our.app", "x".repeat(256))) {
            assertFalse(sessions.announce(1, name, null, true))
        }
        assertFalse(sessions.announce(1, "app1", "app2", true))
        assertFalse(sessions.announce(1, "app1", null, false))
        assertEquals(MediaStatus.NEED_PLAYER, apply())
        assertTrue(calls.isEmpty())
        assertTrue(sessions.announce(1, "app1", "app1", true))
        assertEquals(MediaStatus.ACTIVE, apply())
        assertTrue(sessions.announce(2, "app2", null, true))
        assertEquals(MediaStatus.NEED_PLAYER, apply())
        assertEquals(listOf("create 1", "release 1"), calls)
        sessions.close(1)
        assertEquals(MediaStatus.ACTIVE, apply())
        sessions.announce(2, "app2", null, false)
        assertEquals(MediaStatus.NEED_PLAYER, apply())
        assertEquals(listOf("create 1", "release 1", "create 2", "release 2"), calls)
    }

    @Test fun routeCallConcurrentAudioAndPauseAllStopProcessing() {
        sessions.announce(1, "app1", null, true)
        for (routed in listOf(false, true)) for (busy in listOf(false, true)) {
            for (active in listOf(false, true)) for (other in listOf(false, true)) {
                val audio = MediaPlayback(routed, busy, active, other)
                val expected = when {
                    busy || other -> MediaStatus.SUSPENDED
                    !routed -> MediaStatus.WRONG_ROUTE
                    !active -> MediaStatus.WAITING
                    else -> MediaStatus.ACTIVE
                }
                assertEquals(MediaStatus.ACTIVE, apply())
                assertEquals(expected, apply(audio))
                if (expected != MediaStatus.ACTIVE) assertEquals("release 1", calls.last())
            }
        }
        assertEquals(MediaStatus.ACTIVE, apply())
        assertEquals(MediaStatus.FLAT, apply(curve = MediaCurve.flat))
        engine.stop()
        assertEquals(creates, calls.count { it.startsWith("release") })
    }

    @Test fun repeatedSignalsAvoidExtraDspWorkButAReusedIdBelongsToANewPlayer() {
        sessions.announce(7, "app1", null, true)
        repeat(10_000) {
            assertFalse(sessions.announce(7, "app1", null, true))
            assertEquals(MediaStatus.ACTIVE, apply(curve = MediaCurve.flat.setLevel(0, -10)))
        }
        val changed = profile.setBalance(2)
        repeat(100) { apply(curve = changed) }
        assertEquals(listOf("create 7", "update 7"), calls)
        sessions.close(7)
        sessions.announce(7, "app1", null, true)
        apply()
        sessions.announce(7, "app2", null, true)
        apply()
        engine.stop()
        engine.stop()
        assertEquals(listOf("create 7", "update 7", "release 7", "create 7", "release 7",
            "create 7", "release 7"), calls)
    }

    @Test fun losingEffectControlReleasesItAndNeverReacquiresAgainstTheSameOwner() {
        sessions.announce(9, "app", null, true)
        apply()
        control = false
        repeat(20) { assertEquals(MediaStatus.UNAVAILABLE, apply()) }
        control = true
        assertEquals(MediaStatus.UNAVAILABLE, apply())
        assertEquals(listOf("create 9", "release 9"), calls)
        sessions.close(9)
        sessions.announce(10, "app", null, true)
        assertEquals(MediaStatus.ACTIVE, apply())
        fail = true
        assertEquals(MediaStatus.UNAVAILABLE, apply(curve = profile.setBalance(-1)))
        assertEquals("release 10", calls.last())
        engine.stop()
        repeat(1000) { assertEquals(MediaStatus.UNAVAILABLE, apply()) }
        assertEquals(3, creates)
    }

    @Test fun aFlatCurveNeedsNeitherAPlayerNorAnEffect() {
        assertEquals(MediaStatus.FLAT, apply(curve = MediaCurve.flat))
        assertEquals(MediaStatus.FLAT, apply(playing.copy(playing = false), MediaCurve.flat))
        assertEquals(0, creates)
    }

    @Test fun aCheckedAudioFailureDoesNotKillTheWorkerOrLeaveAnEffectEnabled() {
        val vendor = MediaEngine { _, _ ->
            object : MediaEffect {
                override fun update(curve: MediaCurve): Unit = throw Exception("vendor error")
                override fun controlled() = true
                override fun release() { calls += "release" }
            }
        }
        sessions.announce(9, "player", null, true)
        assertEquals(MediaStatus.ACTIVE, vendor.evaluate(playing, sessions.player, profile))
        assertEquals(MediaStatus.UNAVAILABLE, vendor.evaluate(playing, sessions.player, profile.setBalance(2)))
        assertEquals(listOf("release"), calls)
    }

    @Test fun anOverflowDoesNotSilentlyPromoteTheWrongSession() {
        repeat(10_000) { sessions.announce(it + 1, "player", null, true) }
        repeat(8) { sessions.close(it + 1) }
        assertNull(sessions.player)
        assertEquals(MediaStatus.NEED_PLAYER, apply())
        sessions.clear()
        assertTrue(sessions.announce(42, "player", null, true))
        assertEquals(MediaStatus.ACTIVE, apply())
    }
}
