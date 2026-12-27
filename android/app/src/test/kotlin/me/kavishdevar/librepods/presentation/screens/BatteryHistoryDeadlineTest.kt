package me.kavishdevar.librepods.presentation.screens

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import me.kavishdevar.librepods.data.BatteryComponent
import me.kavishdevar.librepods.data.DisplayBattery
import org.junit.Assert.*
import org.junit.Test

class BatteryHistoryDeadlineTest {
    private val day = 86_400_000L
    private val changes = MutableStateFlow(0)
    private var readings = listOf(100L, 200L, 300L)
    private var displayed = emptyList<DisplayBattery>()
    private var reads = 0

    private fun read(now: Long): List<DisplayBattery> {
        reads++
        return listOf(BatteryComponent.LEFT, BatteryComponent.RIGHT, BatteryComponent.CASE).mapIndexed { i, id ->
            val time = readings.getOrNull(i)?.takeIf { now - it in 0L..day }
            if (time != null) DisplayBattery(id, 20 * i, historical = true, observedAt = time)
            else DisplayBattery(id)
        }
    }

    @Test fun eachComponentExpiresOnceWithNoMinutePolling() = runTest {
        val now = { 300L + testScheduler.currentTime }
        backgroundScope.launch {
            changes.map { Unit }.observeBatteryHistory(1, now, { read(now()) }) { displayed = it }
        }
        advanceTimeBy(day - 200)
        runCurrent()
        assertEquals(listOf(0, 20, 40), displayed.map { it.level })
        assertEquals(1, reads)
        advanceTimeBy(1)
        runCurrent()
        assertEquals(listOf(null, 20, 40), displayed.map { it.level })
        advanceTimeBy(100)
        runCurrent()
        assertEquals(listOf(null, null, 40), displayed.map { it.level })
        advanceTimeBy(day * 30)
        assertTrue(displayed.all { it.level == null })
        assertEquals(4, reads)
    }

    @Test fun aNewReportOrClockChangeReplacesTheOldDeadline() = runTest {
        var offset = 300L
        val now = { offset + testScheduler.currentTime }
        val observer = backgroundScope.launch {
            changes.map { Unit }.observeBatteryHistory(1, now, { read(now()) }) { displayed = it }
        }
        advanceTimeBy(day - 201)
        readings = listOf(now())
        changes.value++
        advanceTimeBy(500)
        assertEquals(2, reads)
        assertEquals(listOf(0, null, null), displayed.map { it.level })
        offset += day
        changes.value++
        runCurrent()
        assertTrue(displayed.all { it.level == null })
        offset -= day
        changes.value++
        runCurrent()
        assertEquals(0, displayed.first().level)
        observer.cancel()
        advanceTimeBy(day * 3)
        assertEquals(4, reads)
    }
}
