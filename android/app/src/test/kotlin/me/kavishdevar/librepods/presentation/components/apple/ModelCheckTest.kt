// SPDX-License-Identifier: GPL-3.0-or-later
package me.kavishdevar.librepods.presentation.components.apple

import me.kavishdevar.librepods.R
import me.kavishdevar.librepods.core.devices.AirPodsModel
import me.kavishdevar.librepods.core.devices.AirPodsSpecs
import me.kavishdevar.librepods.core.devices.AppleMetadata
import me.kavishdevar.librepods.core.devices.ModelReport
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ModelCheckTest {
    @Test fun acceptsShortAndFullWidthNumbersWithoutGuessingAPrefixOrSerial() {
        for (input in listOf("  A3441 ", "a3441", "3441", "A 3441", "Ａ３４４１", "ａ３４４１", "A٣٤٤١")) {
            assertEquals(input, "A3441", printedNumber(input))
        }
        for (input in listOf("A", " ", "AA3441", "B3441", "A34411", "A344", "3 441", "A3441/A3049",
            "Serial A3441", "A3441\u0000", "A30.9", "3".repeat(600))) {
            assertNull(input, printedNumber(input))
        }
    }

    @Test fun staleReportCannotAdvertiseStoredOrChangedModelAsLive() {
        val metadata = AppleMetadata(modelNumber = "A3441", model = AirPodsModel.AIRPODS_PRO_2_USBC)
        val report = ModelReport(23, "A3441")
        assertEquals(AirPodsModel.AIRPODS_5_WCC, metadata.aboutModel(report, 23).family)
        assertTrue(metadata.aboutModel(report, 23).live)
        assertFalse(metadata.aboutModel(report, null).live)
        assertFalse(metadata.aboutModel(report, 24).live)
        assertFalse(metadata.aboutModel(report.copy(number = "A3049"), 23).live)
        assertFalse(metadata.aboutModel(null, 23).live)
        assertFalse(AppleMetadata().aboutModel(ModelReport(23, ""), 23).live)
    }

    @Test fun absentAndFutureReportsAllowLookupWithoutMakingAMismatchClaim() {
        val missing = AppleMetadata().aboutModel(null, null)
        assertNull(missing.number)
        assertEquals(AirPodsModel.UNKNOWN, missing.family)
        assertNull(missing.lookup("A3441")!!.result)
        assertEquals(AirPodsModel.AIRPODS_MAX_2, missing.lookup("A3454")!!.family)
        val unknown = AppleMetadata(modelNumber = "A9999", model = AirPodsModel.AIRPODS_PRO_2_USBC)
            .aboutModel(ModelReport(1, "A9999"), 1)
        assertTrue(unknown.live)
        assertEquals(AirPodsModel.UNKNOWN, unknown.family)
        assertEquals("A9999", unknown.number)
        assertEquals(R.string.model_unlisted, unknown.lookup("A9999")!!.result)
        assertNull(unknown.lookup("A3441")!!.result)
    }

    @Test fun everySupportedNumberMapsToOneFamilyAndVariantsStaySeparate() {
        val codes = AirPodsModel.entries.flatMap { family ->
            AirPodsSpecs.getSpec(family).modelNumbers.map { it to family }
        }
        assertEquals(codes.size, codes.map { it.first }.toSet().size)
        assertTrue(codes.isNotEmpty())
        for ((number, family) in codes) {
            val reported = AppleMetadata(modelNumber = number).aboutModel(null, null)
            assertEquals(family, reported.family)
            for ((other, expected) in codes) {
                val result = reported.lookup(other)!!
                assertEquals(expected, result.family)
                assertEquals(when {
                    number == other -> R.string.model_agrees
                    family == expected -> R.string.model_related
                    else -> R.string.model_differs
                }, result.result)
            }
        }
        val usb = AppleMetadata(modelNumber = "A3049").aboutModel(null, null)
        assertEquals(R.string.model_differs, usb.lookup("A3441")!!.result)
        assertEquals(R.string.model_differs, usb.lookup("A2931")!!.result)
        assertEquals(R.string.model_related, usb.lookup("A3047")!!.result)
    }
}
