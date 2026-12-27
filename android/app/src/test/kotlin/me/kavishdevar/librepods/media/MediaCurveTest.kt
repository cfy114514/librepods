// SPDX-License-Identifier: GPL-3.0-or-later
// Adapted from Howenxiang's librepods-org/librepods#1042 (f28ec991).
package me.kavishdevar.librepods.media

import org.junit.Assert.*
import org.junit.Test

class MediaCurveTest {
    @Test fun aBandEditUpdatesOnlyTheOutputBandsWhoseGainsActuallyChange() {
        val base = MediaCurve.flat.setLevel(3, -4)
        assertEquals(1 shl 3, base.changedBands(MediaCurve.flat))
        assertEquals(1 shl 11, base.copyLevels(0).changedBands(base))
        assertEquals(0, base.setStrength(19).changedBands(base))
        val contour = MediaCurve.flat.importThresholds(List(16) { it * 6f })!!.setStrength(15)
        val random = kotlin.random.Random(1042)
        var before = contour
        var both = 0
        repeat(4_000) {
            val band = random.nextInt(8)
            val next = when (it % 5) {
                0 -> before.setBalance(random.nextInt(-60, 61))
                1 -> before.setStrength(random.nextInt(21))
                else -> before.setLevel(band + random.nextInt(2) * 8, -random.nextInt(21))
            }
            val mask = next.changedBands(before)
            if (it % 5 >= 2 && mask.countOneBits() == 2) both++
            for (slot in 0..15) {
                val change = before.gain(slot / 8, slot % 8) != next.gain(slot / 8, slot % 8)
                assertEquals(change, (mask and (1 shl slot)) != 0)
            }
            before = next
        }
        assertTrue(both > 0)
    }

    @Test fun manualModeIsFlatAndOffWithoutAProfile() {
        val c = MediaCurve.flat
        assertTrue(c.neutral)
        assertFalse(c.imported)
        for (i in 0..15) assertEquals(0, c.level(i))
        assertEquals(-3.5f, c.setLevel(8, -7).gain(1, 0), 0f)
        assertTrue(c.importThresholds(List(16) { 12f })!!.neutral)
    }

    @Test fun bothDirectionsAreSymmetricAndAttenuateTheOppositeEarFirst() {
        for (near in -20..0) for (far in -20..0) {
            val left = MediaCurve.flat.setLevel(0, near).setLevel(8, far)
            val right = MediaCurve.flat.setLevel(8, near).setLevel(0, far)
            var previousNear = near / 2f
            var previousFar = far / 2f
            for (step in 0..60) {
                val a = left.setBalance(-step)
                val b = right.setBalance(step)
                val l = a.gain(0, 0)
                val r = a.gain(1, 0)
                assertEquals(l, b.gain(1, 0), 0f)
                assertEquals(r, b.gain(0, 0), 0f)
                assertTrue(l in previousNear..0f)
                assertTrue(r in -30f..previousFar)
                assertTrue(l - r <= 30f)
                if (step <= 40) {
                    assertEquals(near / 2f, l, 0f)
                    assertEquals((far - step) / 2f, r, 0f)
                }
                if (l > near / 2f) assertEquals(-30f, r, 0f)
                previousNear = l
                previousFar = r
            }
            assertEquals(0f, previousNear, 0f)
            assertEquals(-30f, previousFar, 0f)
        }
    }

    @Test fun balanceAndTrimsResetWithoutLosingTheContour() {
        val c = MediaCurve.flat.importThresholds(List(16) { if (it < 8) 0f else 40f })!!
            .setStrength(20)
        assertEquals(-10f, c.gain(0, 0), 0f)
        assertEquals(0f, c.gain(1, 0), 0f)
        val changed = c.setBalance(70).setLevel(0, -10)
        assertEquals(-50..-40, changed.changes(0))
        assertEquals(0..0, changed.changes(1))
        assertArrayEquals(c.encode(), changed.reset().encode())
    }

    @Test fun quantizedCurveAndManualModeRoundTripAtEveryBalancePosition() {
        val base = MediaCurve.flat.setLevel(0, -14).setLevel(15, -7)
        val profile = base.importThresholds(List(16) { 2.5f * it })!!.setStrength(13)
        for (curve in listOf(base, profile)) for (balance in -60..60) {
            val c = curve.setBalance(balance)
            val copy = requireNotNull(MediaCurve.decode(c.encode()))
            assertEquals(balance, copy.balance)
            assertEquals(c.imported, copy.imported)
            assertEquals(c, copy)
            assertEquals(c.hashCode(), copy.hashCode())
            assertArrayEquals(c.encode(), copy.encode())
        }
    }

    @Test fun badInputAndCorruptSettingsAreRejected() {
        val c = MediaCurve.flat
        assertNull(c.importThresholds(List(15) { 0f }))
        assertNull(c.importThresholds(List(16) { Float.NaN }))
        assertNull(c.importThresholds(List(16) { -21f }))
        assertNull(MediaCurve.decode(c.encode().copyOf(35)))
        for (index in listOf(0, 1, 2, 3, 4, 20)) {
            assertNull(MediaCurve.decode(c.encode().apply { this[index] = 99 }))
        }
    }

    @Test fun copyingVisibleLevelsAccountsForAsymmetricContoursWithoutMovingBalance() {
        val profile = MediaCurve.flat.importThresholds(List(16) { (it * 7).toFloat() })!!
            .setLevel(0, -20).setLevel(15, -13).setBalance(28)
        for (ear in 0..1) {
            val copy = profile.copyLevels(ear)
            assertEquals(28, copy.balance)
            for (band in 0..7) {
                assertEquals(profile.level(ear * 8 + band), copy.level(band))
                assertEquals(copy.level(band), copy.level(band + 8))
            }
            assertEquals(copy, MediaCurve.decode(copy.encode()))
        }
    }

    @Test fun allLegalTrimsAndBalancePositionsStayWithinThePassiveRangeOnAllBands() {
        val bands = List(16) { if (it % 3 == 0) -20f else 120f }
        val base = MediaCurve.flat.importThresholds(bands)!!.setStrength(20)
        var count = 0
        for (trim in -20..0) {
            val curve = (0..15).fold(base) { c, slot -> c.setLevel(slot, if (slot % 2 == 0) trim else -20 - trim) }
            for (strength in 0..20) for (step in -60..60) {
                val adjusted = curve.setStrength(strength).setBalance(step)
                for (slot in 0..15) {
                    val gain = adjusted.gain(slot / 8, slot % 8)
                    assertTrue(gain in -30f..0f)
                    assertEquals((gain * 2).toInt().toFloat(), gain * 2, 0f)
                    count++
                }
            }
        }
        assertEquals(21 * 21 * 121 * 16, count)
    }

    @Test fun channelPairsHaveNeutralCenterAndLfeOnSupportedLayouts() {
        assertFalse(MixerLayout.supported(1))
        assertFalse(MixerLayout.supported(10))
        for (size in listOf(2, 6, 8, 12)) for (i in 0 until size) {
            if (i == 2 || i == 3) assertNull(MixerLayout.side(size, i))
            else assertEquals(i % 2, MixerLayout.side(size, i))
        }
    }
}
