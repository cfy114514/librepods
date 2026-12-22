package me.kavishdevar.librepods.data

import org.junit.Assert.*
import org.junit.Test

class SystemBatteryLevelTest {
    private fun reportForPercent(percent: Int) =
        systemHeadsetBatteryReport(listOf(Battery(BatteryComponent.LEFT, percent, BatteryStatus.NOT_CHARGING)))

    @Test fun liveZeroAndOneValidBudArePreservedWithoutInventingDefaults() {
        assertEquals(0, systemHeadsetBatteryReport(listOf(
            Battery(BatteryComponent.LEFT, 0, BatteryStatus.NOT_CHARGING),
            Battery(BatteryComponent.RIGHT, 80, BatteryStatus.DISCONNECTED))).percent)
        assertEquals(43, systemHeadsetBatteryReport(listOf(
            Battery(BatteryComponent.RIGHT, 43, BatteryStatus.OPTIMIZED_CHARGING))).percent)
        assertNull(systemHeadsetBatteryReport(emptyList()).percent)
    }

    @Test fun staleInvalidAndCaseOnlyReadingsCannotBecomeSystemHeadsetLevels() {
        assertNull(systemHeadsetBatteryReport(listOf(
            Battery(BatteryComponent.LEFT, 58, BatteryStatus.DISCONNECTED),
            Battery(BatteryComponent.RIGHT, 127, BatteryStatus.NOT_CHARGING),
            Battery(BatteryComponent.CASE, 100, BatteryStatus.CHARGING))).percent)
        assertNull(systemHeadsetBatteryReport(listOf(Battery(BatteryComponent.LEFT, 60, 127))).percent)
        assertEquals(58, systemHeadsetBatteryReport(listOf(
            Battery(BatteryComponent.LEFT, 65, BatteryStatus.NOT_CHARGING),
            Battery(BatteryComponent.RIGHT, 58, BatteryStatus.CHARGING),
            Battery(BatteryComponent.CASE, 1, BatteryStatus.NOT_CHARGING))).percent)
    }

    @Test fun appleVendorIndicatorMatchesAospDecoderAndItsTenPercentResolution() {
        for (percent in 1..100) {
            val indicator = reportForPercent(percent).vendorIndicator!!
            assertTrue(indicator in 0..9)
            val decodedByAosp = (indicator + 1) * 10
            assertTrue(decodedByAosp in percent..(percent + 9))
            if (percent % 10 == 0) assertEquals(percent, decodedByAosp)
        }
        assertEquals(0, reportForPercent(10).vendorIndicator)
        assertEquals(4, reportForPercent(50).vendorIndicator)
        assertEquals(9, reportForPercent(100).vendorIndicator)
    }

    @Test fun zeroAndInvalidPercentagesAreNeverMisrepresentedByAppleVendorEvents() {
        listOf(-1, 0, 101, 127, 255).forEach { assertNull(reportForPercent(it).vendorIndicator) }
    }

    @Test fun minimumIncludesLaterValidReportsWithoutUsingOnlyTheirLowBytes() {
        val readings = List(16) { Battery(BatteryComponent.LEFT, 70, BatteryStatus.CHARGING) } + listOf(
            Battery(260, 1, BatteryStatus.NOT_CHARGING),
            Battery(BatteryComponent.RIGHT, 257, BatteryStatus.NOT_CHARGING),
            Battery(BatteryComponent.RIGHT, 2, 258),
            Battery(BatteryComponent.LEFT, 11, BatteryStatus.OPTIMIZED_CHARGING),
            Battery(BatteryComponent.LEFT, 40, BatteryStatus.NOT_CHARGING),
        )
        for (order in listOf(readings, readings.reversed())) {
            val report = systemHeadsetBatteryReport(order)
            assertEquals(11, report.percent)
            assertEquals(1, report.vendorIndicator)
        }
    }
}
