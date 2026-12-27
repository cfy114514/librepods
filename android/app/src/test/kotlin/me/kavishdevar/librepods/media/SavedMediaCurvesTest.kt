package me.kavishdevar.librepods.media

import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test

internal class SavedMediaCurvesTest {
    @Test fun checkingNeverDeletesAndAnIncompleteEraseCanBeRetriedOnce() = runTest {
        var inaccessible = true
        var stored = 2
        var attempts = 0
        var updates = 0
        val files = object : CurveFiles {
            override fun hasCopies(): Boolean {
                check(!inaccessible)
                return stored != 0
            }
            override fun deleteCopies() {
                attempts++
                if (attempts == 1) error("read only")
                stored--
            }
        }
        val copies = SavedMediaCurves(this, files, StandardTestDispatcher(testScheduler)) { updates++ }
        copies.deleteConfirmed()
        copies.check()
        copies.deleteConfirmed()
        runCurrent()
        assertEquals(Copies.READ_ERROR, copies.state.value)
        copies.deleteConfirmed()
        assertEquals(0, attempts)
        inaccessible = false
        copies.check()
        runCurrent()
        assertEquals(Copies.AVAILABLE, copies.state.value)
        repeat(3) { step ->
            repeat(100) {
                copies.deleteConfirmed()
                copies.check()
            }
            assertEquals(Copies.DELETING, copies.state.value)
            runCurrent()
            assertEquals(if (step == 2) Copies.DELETED else Copies.DELETE_ERROR, copies.state.value)
            assertEquals(step + 1, updates)
            assertEquals(step + 1, attempts)
        }
        copies.deleteConfirmed()
        copies.check()
        runCurrent()
        assertEquals(Copies.NONE, copies.state.value)
        assertEquals(3, attempts)
    }
}
