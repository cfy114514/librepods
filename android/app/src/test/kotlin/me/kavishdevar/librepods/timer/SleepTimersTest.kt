package me.kavishdevar.librepods.timer

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import me.kavishdevar.librepods.core.bluetooth.MacAddress
import me.kavishdevar.librepods.data.ListeningTarget
import me.kavishdevar.librepods.utils.SleepTimerRecord
import me.kavishdevar.librepods.utils.TimerClock
import org.junit.Assert.*
import org.junit.Test
import java.io.IOException

class SleepTimersTest {
    private val first = MacAddress("AA:BB:CC:DD:EE:01")
    private val second = MacAddress("AA:BB:CC:DD:EE:02")
    private var time = TimerClock(1_000_000, 100_000, 3)
    private val alarms = mutableMapOf<String, Long>()
    private var persisted = emptyList<SleepTimerRecord>()
    private var refuseWrite = false
    private fun timers() = SleepTimers(object : TimerStorage {
        override fun load() = persisted
        override fun save(records: Collection<SleepTimerRecord>) {
            if (refuseWrite) throw IOException()
            persisted = records.toList()
        }
    }, object : TimerAlarms {
        override fun arm(token: String, delayMillis: Long) { alarms[token] = delayMillis }
        override fun cancel(token: String) { alarms.remove(token) }
    }) { time }

    private fun advance(millis: Long) {
        time = time.copy(wall = time.wall + millis, elapsed = time.elapsed + millis)
    }

    private fun target(mac: MacAddress, session: Long = 1) =
        ListeningTarget(mac, session, "AirPods", true, listOf(1, 3, 4, 2), 2)

    @Test fun timersAreIndependentAndStaleIntentsCannotClaimOrCancelReplacements() = runBlocking {
        val timers = timers()
        timers.start(first, 1, 2)
        val old = persisted.single()
        timers.start(second, 4, 4)
        timers.start(first, 2, 3)
        timers.cancel(first, old.token)
        assertFalse(timers.fire(old.token))
        assertEquals(2, timers.records.value.size)
        assertEquals(2, alarms.size)
        assertFalse(old.token in alarms)
        assertEquals(3, timers.records.value.getValue(first.value).mode)
        assertEquals(4, timers.records.value.getValue(second.value).mode)
        timers.cancel(first)
        assertEquals(second.value, persisted.single().address)
        assertEquals(1, alarms.size)
    }

    @Test fun aFailedReplacementKeepsThePreviousTaskAndAlarm() = runBlocking {
        val timers = timers()
        timers.start(first, 1, 3)
        val original = persisted.single()
        refuseWrite = true
        assertTrue(runCatching { timers.start(first, 5, 2) }.exceptionOrNull() is IOException)
        assertEquals(original, persisted.single())
        assertEquals(original, timers.records.value.getValue(first.value))
        assertEquals(setOf(original.token), alarms.keys)
    }

    @Test fun earlyRepeatedAndLateWakeupsDoNotShiftTheGraceWindow() = runBlocking {
        val timers = timers()
        timers.start(first, 1, 2)
        val token = persisted.single().token
        advance(15_000)
        assertFalse(timers.fire(token))
        assertEquals(45_000L, alarms[token])
        advance(65_000)
        assertTrue(timers.fire(token))
        val delivery = persisted.single()
        assertEquals(10_000L, alarms[token])
        assertTrue(timers.canDeliver(delivery, first))
        assertFalse(timers.canDeliver(delivery, second))
        advance(9_999)
        assertTrue(timers.fire(token))
        assertEquals(delivery, persisted.single())
        advance(1)
        assertFalse(timers.canDeliver(delivery, first))
        assertFalse(timers.fire(token))
        assertTrue(alarms.isEmpty())
        assertTrue(persisted.isEmpty())
    }

    @Test fun restartDropsOverdueRecordsAndRestoresOnlyValidFutureTimers() = runBlocking {
        val original = timers()
        original.start(first, 1, 2)
        original.start(second, 10, 3)
        persisted += persisted.first().copy(token = "", address = "wrong")
        advance(90_000)
        val restart = timers()
        restart.restore()
        assertEquals(second.value, persisted.single().address)
        assertEquals(510_000L, alarms.values.single())
        time = time.copy(wall = time.wall + 1_000, elapsed = 200, boot = 4)
        timers().restore(afterReboot = true)
        assertEquals(509_000L, alarms.values.single())
        assertEquals(4, persisted.single().boot)
    }

    @Test fun recoveryWillNotAcceptTwoTimersWithTheSameToken() = runBlocking {
        timers().start(first, 1, 2)
        persisted += persisted.single().copy(address = second.value)
        val restart = timers()
        restart.restore()
        assertTrue(restart.records.value.isEmpty())
        assertFalse(restart.fire(persisted.first().token))
    }

    @Test fun deliveryIsForOnePeerAndAReplacementSessionCannotReceiveTheWrite() = runBlocking {
        val timers = timers()
        timers.start(first, 1, 3)
        advance(60_000)
        timers.fire(persisted.single().token)
        val timer = persisted.single()
        val targets = MutableStateFlow(mapOf(first to target(first), second to target(second)))
        var checks = 0
        timers.deliver(timer, first, targets) { target, valid ->
            assertEquals(first, target.address)
            assertTrue(valid())
            targets.value = mapOf(first to target(first, 2))
            assertFalse(valid())
            runBlocking { timers.cancel(first, timer.token) }
            checks++
            false
        }
        assertEquals(1, checks)
        assertTrue(persisted.isEmpty())
    }

    @Test fun acceptedDeliveryIsConsumedOnlyOnce() = runBlocking {
        val timers = timers()
        timers.start(first, 1, 4)
        advance(60_000)
        timers.fire(persisted.single().token)
        val timer = persisted.single()
        val targets = MutableStateFlow(mapOf(first to target(first)))
        var sends = 0
        repeat(2) {
            timers.deliver(timer, first, targets) { _, valid ->
                assertTrue(valid())
                sends++
                true
            }
        }
        assertEquals(1, sends)
        assertTrue(alarms.isEmpty())
        assertTrue(timers.records.value.isEmpty())
    }
}
