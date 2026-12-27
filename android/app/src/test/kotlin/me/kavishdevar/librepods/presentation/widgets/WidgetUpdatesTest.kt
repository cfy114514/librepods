package me.kavishdevar.librepods.presentation.widgets

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import me.kavishdevar.librepods.core.bluetooth.MacAddress
import me.kavishdevar.librepods.data.DisplayBattery
import me.kavishdevar.librepods.data.ListeningTarget
import org.junit.Assert.*
import org.junit.Test

class WidgetUpdatesTest {
    private val updates = WidgetUpdates()
    private val studio = ListeningTarget(MacAddress("AA:BB:CC:DD:EE:01"), 5, "Studio", true, listOf(1, 3, 4, 2), 3)
    private val buds = listOf(DisplayBattery(4, 92), DisplayBattery(2, 67), DisplayBattery(8, 45))
    private val phone = DisplayBattery(0, 80)

    @Test fun oneBatteryDrawForSharedReadingsAndNoRedrawOnUnrelatedModeChanges() {
        var batteryCalls = 0
        var listeningCalls = 0
        val batteryWidgets = intArrayOf(1, 2, 3)
        val controlWidgets = intArrayOf(4, 5)
        repeat(10_000) { tick ->
            val mode = if (tick < 5000) 3 else 2
            val reading = if (tick < 9000) buds else buds.dropLast(1) + DisplayBattery(8, 48)
            updates.battery(batteryWidgets, phone, { reading.toList() }) { ids, payload ->
                assertArrayEquals(batteryWidgets, ids)
                assertEquals(reading, payload)
                batteryCalls++
            }
            updates.listening(controlWidgets, { id ->
                studio.copy(inEar = tick % 2 == 0, current = if (id == 4) mode else 3)
            }) { _, _ -> listeningCalls++ }
        }
        assertEquals(2, batteryCalls)
        assertEquals(3, listeningCalls)
    }

    @Test fun pinnedAndUnpinnedBatteriesSeparateWhenContentDiverges() {
        val headset = listOf(DisplayBattery(DisplayBattery.HEADSET, 92))
        val historical = buds.map { it.copy(historical = true, observedAt = 1L) }
        fun refresh(first: List<DisplayBattery>, second: List<DisplayBattery>, handset: DisplayBattery?) =
            buildMap<List<Int>, List<DisplayBattery>> {
                updates.battery(intArrayOf(1, 2), handset, { if (it == 1) first else second }) { ids, cells ->
                    put(ids.toList(), cells)
                }
            }
        assertEquals(mapOf(listOf(1, 2) to buds), refresh(buds, buds, null))
        assertEquals(mapOf(listOf(2) to headset), refresh(buds, headset, null))
        assertEquals(mapOf(listOf(1) to historical), refresh(historical, headset, null))
        assertEquals(2, refresh(historical, headset, phone).size)
        assertTrue(refresh(historical, headset, phone).isEmpty())
        assertEquals(2, refresh(historical, headset, null).size)
        val newer = historical.map { it.copy(observedAt = 2L) }
        assertEquals(mapOf(listOf(1) to newer), refresh(newer, headset, null))
        updates.clearBatteries()
        assertEquals(2, refresh(newer, headset, null).size)
    }

    @Test fun sameVisibleModeStillReplacesTheCommandOnReconnectRepinOrRestore() {
        val ids = intArrayOf(8)
        val sent = mutableListOf<ListeningTarget?>()
        fun show(value: ListeningTarget?) = updates.listening(ids, { value }) { _, v -> sent.add(v) }
        val reconnected = studio.copy(sessionId = 6)
        val repinned = reconnected.copy(address = MacAddress("AA:BB:CC:DD:EE:02"))
        show(null)
        show(null)
        show(studio)
        show(reconnected)
        show(repinned)
        show(repinned.copy(modes = listOf(3, 2)))
        updates.listening(intArrayOf(), { null }) { _, _ -> fail() }
        show(null)
        assertEquals(listOf(null, 5L, 6L, 6L, 6L, null), sent.map { it?.sessionId })
        assertEquals(repinned.address, sent[3]?.address)
        assertEquals(listOf(3, 2), sent[4]?.modes)
    }

    @Test fun failureRetainsThePreviousFrameForRetry() {
        val ids = intArrayOf(12)
        assertThrows(IllegalStateException::class.java) {
            updates.battery(ids, phone, { buds }) { _, _ -> error("launcher failed") }
        }
        assertThrows(IllegalStateException::class.java) {
            updates.listening(ids, { studio }) { _, _ -> error("launcher failed") }
        }
        var retries = 0
        repeat(2) {
            updates.battery(ids, phone, { buds }) { _, _ -> retries++ }
            updates.listening(ids, { studio }) { _, _ -> retries++ }
        }
        assertEquals(2, retries)
    }

    @Test fun serviceStopReplacesAFrameAlreadyBeingPreparedAndRejectsQueuedWork() = runTest {
        val owner = Any()
        val active = MutableStateFlow<Any?>(owner)
        val frames = mutableListOf<String>()
        val output = WidgetPublisher(active, this) { frames += "offline" }
        val prepared = CompletableDeferred<Unit>()
        launch { output.publish(owner) { prepared.await(); frames += "started" } }
        runCurrent()
        active.value = null
        output.redrawOffline()
        launch { output.publish(owner) { frames += "stale" } }
        runCurrent()
        prepared.complete(Unit)
        runCurrent()
        assertEquals(listOf("started", "offline"), frames)
    }

    @Test fun anOldShutdownCannotOverwriteANewServiceOrItsFirstWidget() = runTest {
        val old = Any()
        val replacement = Any()
        val active = MutableStateFlow<Any?>(old)
        val frames = mutableListOf<String>()
        val output = WidgetPublisher(active, this) { frames += "offline" }
        active.value = null
        output.redrawOffline()
        active.value = replacement
        output.publish(replacement) { frames += "new" }
        runCurrent()
        output.publish(old) { frames += "retired" }
        assertSame(replacement, active.value)
        assertEquals(listOf("new"), frames)
    }

    @Test fun cancellingAPendingReadStillLetsTheApplicationClearTheLastFrame() = runTest {
        val owner = Any()
        val active = MutableStateFlow<Any?>(owner)
        val frames = mutableListOf<String>()
        val output = WidgetPublisher(active, this) { frames += "offline" }
        val reading = launch {
            output.publish(owner) {
                frames += "reading"
                kotlinx.coroutines.awaitCancellation()
            }
        }
        runCurrent()
        active.value = null
        output.redrawOffline()
        runCurrent()
        assertEquals(listOf("reading"), frames)
        reading.cancel()
        runCurrent()
        assertEquals(listOf("reading", "offline"), frames)
    }

    @Test fun restoreSurvivesConflationAndCanInvalidateAnInFlightFrame() = runBlocking {
        val ids = intArrayOf(3)
        var cycles = 0
        val sent = mutableListOf<Int>()
        updates.request()
        updates.collect {
            cycles++
            updates.battery(ids, null, { buds }) { _, _ -> sent.add(cycles) }
            when (cycles) {
                1 -> updates.request()
                2 -> {
                    updates.request(force = true)
                    repeat(1000) { updates.request() }
                    updates.close()
                }
                3 -> Unit
                else -> fail("extra refresh")
            }
        }
        assertEquals(3, cycles)
        assertEquals(listOf(1, 3), sent)
    }
}
