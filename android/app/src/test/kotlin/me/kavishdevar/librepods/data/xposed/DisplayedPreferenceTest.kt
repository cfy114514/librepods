package me.kavishdevar.librepods.data.xposed

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DisplayedPreferenceTest {
    private var available = true
    private var actual = false
    private var readCount = 0
    private val preference = DisplayedPreference(object : XposedRemotePref {
        override fun isAvailable() = available
        override fun getBoolean(key: String, def: Boolean): Boolean {
            readCount++
            check(available)
            assertEquals("setting", key)
            return actual
        }

        override fun putBoolean(key: String, value: Boolean) {
            check(available)
            assertEquals("setting", key)
            actual = value
        }
    }, "setting")

    @Test fun displayIsSharedButActionsAlwaysRecheckTheRemoteValue() {
        actual = true
        preference.refresh()
        repeat(10_000) { assertTrue(preference.displayed.value) }
        assertEquals(1, readCount)
        actual = false
        assertFalse(preference.readCurrent())
        assertEquals(2, readCount)
        preference.refresh()
        assertFalse(preference.displayed.value)
    }

    @Test fun serviceLossClearsTheDisplayAndAFailedWriteDoesNotEnableIt() {
        preference.set(true)
        assertTrue(preference.displayed.value)
        available = false
        assertFalse(preference.readCurrent())
        preference.refresh()
        assertFalse(preference.displayed.value)
        preference.set(true)
        assertFalse(preference.displayed.value)
        available = true
        preference.refresh()
        assertTrue(preference.displayed.value)
        preference.set(false)
        assertFalse(actual)
        assertFalse(preference.displayed.value)
    }
}
