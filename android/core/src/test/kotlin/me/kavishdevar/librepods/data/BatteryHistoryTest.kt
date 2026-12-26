package me.kavishdevar.librepods.data

import org.junit.Assert.*
import org.junit.Test

class BatteryHistoryTest {
    private val first = "AA:BB:CC:DD:EE:01"
    private val second = "AA:BB:CC:DD:EE:02"
    private val time = 1_000_000L
    private fun left(level: Int, status: Int = BatteryStatus.NOT_CHARGING) = Battery(BatteryComponent.LEFT, level, status)

    @Test fun aSingleHeadsetLevelPersistsZeroWithoutBorrowingAnEarbudSlot() {
        val initial = BatteryHistorySnapshot().merge(first, listOf(left(77)), time)
        val single = Battery(DisplayBattery.HEADSET, 0, BatteryStatus.CHARGING)
        val updated = initial.merge(first, listOf(single), time + 1)
        assertEquals(BatteryHistoryReading(0, time + 1), updated.readings[DisplayBattery.HEADSET])
        assertEquals(BatteryHistoryReading(77, time), updated.readings[BatteryComponent.LEFT])
        for (missing in listOf(single.copy(status = BatteryStatus.DISCONNECTED), single.copy(level = 127))) {
            assertEquals(updated, updated.merge(first, listOf(missing), time + 2))
        }
        val other = updated.merge(second, listOf(single.copy(level = 21)), time + 3)
        assertEquals(setOf(DisplayBattery.HEADSET), other.readings.keys)
    }

    @Test fun unchangedHeadsetLevelIsThrottledButARealLevelChangeIsNot() {
        val initial = BatteryHistorySnapshot(first, mapOf(DisplayBattery.HEADSET to BatteryHistoryReading(80, time)))
        val gate = BatteryHistoryPersistence()
        gate.saved(initial, 1000)
        val same = initial.copy(readings = mapOf(DisplayBattery.HEADSET to BatteryHistoryReading(80, time + 1)))
        assertFalse(gate.shouldSave(same, 1001))
        val changed = initial.copy(readings = mapOf(DisplayBattery.HEADSET to BatteryHistoryReading(79, time + 2)))
        assertTrue(gate.shouldSave(changed, 1002))
    }

    @Test fun selectedAddressKeepsKotlinWhitespaceAndRequiresAsciiHex() {
        assertSame(first, batteryHistoryIdentity(first))
        assertEquals(first, batteryHistoryIdentity("\u2003aa:Bb:cC:dd:eE:01\u00a0"))
        assertNull(batteryHistoryIdentity(null))
        assertNull(batteryHistoryIdentity("AA-BB:CC:DD:EE:01"))
        assertNull(batteryHistoryIdentity("\uff21A:BB:CC:DD:EE:01"))
        assertNull(batteryHistoryIdentity("AA:BB:CC:DD:EE:0\u0000"))
        assertNull(batteryHistoryIdentity("\u200baa:bb:cc:dd:ee:01"))
    }

    @Test fun existingPreferencesAndSingleHeadsetEntriesDecodeIndependently() {
        val v1 = mapOf(
            "address" to first.lowercase(), "version" to 1,
            "level_4" to 54, "seen_4" to time,
            "level_2" to 75, "seen_2" to time + 2,
            "level_8" to 23, "seen_8" to time - 1
        )
        val original = decodeBatteryHistory(v1)
        assertEquals(first, original.address)
        assertEquals(mapOf(4 to 54, 2 to 75, 8 to 23), original.readings.mapValues { it.value.level })
        for (level in -2..257) {
            for (seen in listOf(-1, 0, time)) {
                val parsed = decodeBatteryHistory(v1 + mapOf("level_1" to level, "seen_1" to seen))
                assertEquals(original.readings, parsed.readings - BatteryComponent.HEADSET)
                val expected = if (level in 0..100 && seen > 0) BatteryHistoryReading(level, seen) else null
                assertEquals(expected, parsed.readings[BatteryComponent.HEADSET])
            }
        }
        assertEquals(original, decodeBatteryHistory(v1 + mapOf("level_1" to "12", "seen_1" to "1")))
        assertEquals(BatteryHistorySnapshot(), decodeBatteryHistory(v1 + ("version" to 2)))
    }

    @Test fun validZeroIsDifferentFromNoReportAndSentinelDoesNotOverwriteHistory() {
        val initial = BatteryHistorySnapshot().merge(first, listOf(left(0)), time)
        val same = initial.merge(first, listOf(left(127), left(-1), left(20, BatteryStatus.DISCONNECTED), left(20, 99)), time + 10)
        assertEquals(BatteryHistoryReading(0, time), same.readings[BatteryComponent.LEFT])
        val display = displayBatteries(first, emptyList(), false, same, true, time + 10)
        assertEquals(0, display[0].level)
        assertTrue(display[0].historical)
        assertNull(display[1].level)
        assertNull(display[2].level)
    }

    @Test fun componentTimesAreIndependentAndUnknownCaseCannotRefreshItsTimestamp() {
        val initial = BatteryHistorySnapshot().merge(first,
            listOf(left(90), Battery(BatteryComponent.CASE, 60, BatteryStatus.NOT_CHARGING)), time)
        val update = initial.merge(first, listOf(left(89), Battery(BatteryComponent.CASE, 127, BatteryStatus.DISCONNECTED)), time + 1000)
        assertEquals(time + 1000, update.readings[BatteryComponent.LEFT]?.observedAt)
        assertEquals(time, update.readings[BatteryComponent.CASE]?.observedAt)
    }

    @Test fun newDeviceCannotInheritAnotherPairsComponents() {
        val initial = BatteryHistorySnapshot().merge(first, listOf(left(90)), time)
        assertTrue(displayBatteries(second, emptyList(), false, initial, true, time).all { it.level == null })
        val update = initial.merge(second, listOf(Battery(BatteryComponent.RIGHT, 80, BatteryStatus.CHARGING)), time + 1000)
        assertEquals(second, update.address)
        assertNull(update.readings[BatteryComponent.LEFT])
        assertEquals(80, update.readings[BatteryComponent.RIGHT]?.level)
        assertTrue(displayBatteries(first, emptyList(), false, update, true, time + 1000).all { it.level == null })
    }

    @Test fun missingLiveComponentUsesHistoryButNeverAnOldChargingIcon() {
        val history = BatteryHistorySnapshot().merge(first,
            listOf(left(90, BatteryStatus.CHARGING), Battery(BatteryComponent.CASE, 60, BatteryStatus.CHARGING)), time)
        val output = displayBatteries(first, listOf(left(89, BatteryStatus.CHARGING)), true, history, true, time + 100)
        assertEquals(89, output[0].level)
        assertTrue(output[0].charging)
        assertFalse(output[0].historical)
        assertEquals(60, output[2].level)
        assertTrue(output[2].historical)
        assertFalse(output[2].charging)
    }

    @Test fun theFirstAvailableLiveDuplicateSuppliesBothLevelAndChargingStatus() {
        val history = BatteryHistorySnapshot().merge(first, listOf(left(90)), time)
        val live = listOf(
            left(127, BatteryStatus.CHARGING),
            left(48),
            left(72, BatteryStatus.OPTIMIZED_CHARGING)
        )
        val output = displayBatteries(first, live, true, history, true, time)
        assertEquals(DisplayBattery(BatteryComponent.LEFT, level = 48), output[0])
    }

    @Test fun disconnectionNeverTreatsTheLastLiveObjectsAsCurrent() {
        val live = listOf(left(90, BatteryStatus.CHARGING))
        assertTrue(displayBatteries(first, live, false, BatteryHistorySnapshot(), true, time).all { it.level == null })
        val history = BatteryHistorySnapshot().merge(first, live, time)
        val reading = displayBatteries(first, live, false, history, true, time + 1)[0]
        assertTrue(reading.historical)
        assertFalse(reading.charging)
    }

    @Test fun expirationDisabledHistoryAndFutureDatesCannotAppearAsKnown() {
        val history = BatteryHistorySnapshot().merge(first, listOf(left(90)), time)
        assertNotNull(displayBatteries(first, emptyList(), false, history, true, time + 100, maxAge = 100)[0].level)
        assertNull(displayBatteries(first, emptyList(), false, history, true, time + 101, maxAge = 100)[0].level)
        assertNull(displayBatteries(first, emptyList(), false, history, false, time)[0].level)
        assertNull(displayBatteries(first, emptyList(), false, history, true, time - 1)[0].level)
        assertNull(displayBatteries("", emptyList(), false, history, true, time)[0].level)
        val corrected = history.merge(first, listOf(left(89)), time - 10)
        assertEquals(time - 10, corrected.readings[BatteryComponent.LEFT]?.observedAt)
    }

    @Test fun signedTimestampExtremesStillRequireAReadingBetweenOneAndNow() {
        val history = BatteryHistorySnapshot(first, mapOf(
            BatteryComponent.LEFT to BatteryHistoryReading(20, 1),
            BatteryComponent.RIGHT to BatteryHistoryReading(40, Long.MAX_VALUE),
            BatteryComponent.CASE to BatteryHistoryReading(60, Long.MIN_VALUE)
        ))
        val latest = displayBatteries(first, emptyList(), false, history, true,
            Long.MAX_VALUE, maxAge = Long.MAX_VALUE - 1)
        assertEquals(listOf(20, 40, null), latest.map { it.level })
        assertEquals(listOf(1L, Long.MAX_VALUE, null), latest.map { it.observedAt })

        val previous = displayBatteries(first, emptyList(), false, history, true,
            Long.MAX_VALUE - 1, maxAge = Long.MAX_VALUE - 1)
        assertEquals(listOf(20, null, null), previous.map { it.level })
        assertTrue(displayBatteries(first, emptyList(), false, history, true,
            Long.MIN_VALUE, maxAge = Long.MAX_VALUE).all { it.level == null })
    }

    @Test fun repeatedReportsAreThrottledButChangesAndDisconnectFlushImmediately() {
        val persistence = BatteryHistoryPersistence()
        var history = BatteryHistorySnapshot()
        var saves = 0
        repeat(100_000) { elapsed ->
            history = history.merge(first, listOf(left(90)), time + elapsed)
            if (persistence.shouldSave(history, elapsed.toLong())) {
                saves++
                persistence.saved(history, elapsed.toLong())
            }
        }
        assertEquals(4, saves)
        assertTrue(persistence.shouldSave(history, 100_000, force = true))
        persistence.saved(history, 100_000)
        assertFalse(persistence.shouldSave(history, 100_001, force = true))
        history = history.merge(first, listOf(left(89)), time + 100_002)
        assertTrue(persistence.shouldSave(history, 100_002))
        assertTrue(persistence.shouldSave(history.merge(second, listOf(left(89)), time + 100_003), 100_003))
    }

    @Test fun bleReadingsRequireKeysBelongingToTheSelectedPair() {
        assertFalse(canRecordBleBattery(first, null, false, null))
        assertFalse(canRecordBleBattery(first, second, false, null))
        assertFalse(canRecordBleBattery(first, first, true, null))
        assertFalse(canRecordBleBattery(first, first, true, second))
        assertTrue(canRecordBleBattery(first.lowercase(), first, true, first))
        assertTrue(canRecordBleBattery(first, first, false, null))
    }
}
