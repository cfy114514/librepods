package me.kavishdevar.librepods.core.utils

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GestureCuesTest {
    private data class Play(val sample: Int, val left: Float = 1f, val right: Float = 1f)
    private val heard = mutableListOf<Play>()
    private val stopped = mutableListOf<Int>()
    private var busy = false
    private val cues = GestureCues(
        play = { id, left, right ->
            if (busy) 0 else {
                heard += Play(id, left, right)
                heard.size
            }
        },
        stop = { stopped += it }
    ).apply { tick = 10; yes = 11; no = 12 }

    @Test fun eachSampleRequiresItsOwnSuccessfulLoadAndNothingIsAutoPlayed() {
        cues.loaded(11, -1)
        cues.loaded(12, 0)
        cues.direction(true, false, 1)
        cues.confirmation(true)
        assertTrue(heard.isEmpty())
        cues.confirmation(false)
        assertEquals(listOf(Play(12)), heard)
        cues.loaded(10, 0)
        cues.loaded(11, 0)
        assertEquals(1, heard.size)
        cues.direction(false, false, 2)
        cues.direction(true, true, 3)
        cues.confirmation(true)
        cues.confirmation(false)
        assertEquals(listOf(Play(12), Play(10, 1f, 0f), Play(10), Play(11), Play(12)), heard)
        assertEquals(listOf(3, 2), stopped)
    }

    @Test fun directionAndAxisDebounceAreIndependentAndABusyPoolDoesNotConsumeTime() {
        cues.loaded(10, 0)
        busy = true
        cues.direction(false, true, 0)
        busy = false
        cues.direction(false, true, 1)
        cues.direction(false, false, 150)
        cues.direction(false, true, 200)
        cues.direction(false, true, 201)
        cues.direction(true, true, 201)
        cues.direction(false, false, 351)
        assertEquals(listOf(Play(10, 0f, 1f), Play(10, 0f, 1f), Play(10), Play(10, 1f, 0f)), heard)
        assertEquals(listOf(1, 2), stopped)
    }

    @Test fun loadingStatusZeroCannotMakeAnInvalidIdPlayable() {
        cues.tick = 0
        cues.yes = 0
        cues.loaded(0, 0)
        cues.direction(false, true, 200)
        cues.confirmation(true)
        assertTrue(heard.isEmpty())
        assertTrue(stopped.isEmpty())
    }
}
