package me.kavishdevar.librepods.services

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PhoneCallWindowTest {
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
