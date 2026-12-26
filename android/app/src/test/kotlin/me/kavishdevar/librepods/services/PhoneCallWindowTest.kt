package me.kavishdevar.librepods.services

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PhoneCallWindowTest {
    @Test fun bothSourcesMustSettleBeforeDispatchAndOnlyTheFirstEdgeInterrupts() {
        val window = PhoneCallWindow()
        assertTrue(window.audioMode(true, 100))
        assertFalse(window.update(true, 110))
        assertFalse(window.audioMode(false, 120))
        assertTrue(window.busy.value)
        assertTrue(window.blocks(125))
        assertFalse(window.update(false, 130))
        assertFalse(window.busy.value)
        assertTrue(window.blocks(130))
        assertFalse(window.blocks(131))
        assertTrue(window.update(true, 150))
        assertFalse(window.audioMode(true, 151))
        window.update(false, 152)
        assertTrue(window.busy.value)
        window.audioMode(false, 200)
        assertTrue(window.blocks(199))
        assertFalse(window.blocks(201))
    }

    @Test fun endingTheCallDoesNotReplayQueuedMediaControls() {
        val window = PhoneCallWindow()
        window.update(false, 100)
        assertFalse(window.blocks(99))
        window.update(true, 200)
        assertTrue(window.blocks(201))
        window.update(true, 300)
        window.update(false, 400)
        assertTrue(window.blocks(201))
        assertTrue(window.blocks(400))
        window.update(false, 500)
        assertFalse(window.blocks(401))
        window.update(true, 600)
        assertTrue(window.blocks(601))
    }
}
