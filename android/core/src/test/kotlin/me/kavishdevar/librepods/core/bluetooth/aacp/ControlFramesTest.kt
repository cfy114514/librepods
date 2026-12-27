package me.kavishdevar.librepods.core.bluetooth.aacp

import org.junit.Assert.*
import org.junit.Test
import kotlin.random.Random

class ControlFramesTest {
    private val reports = mutableListOf<ByteArray>()
    private var invalid = 0
    private var now = 1_000L
    private fun reader() = ControlFrames({ now }, { invalid++ }) { reports += it }
    private val input = reader()
    private val sensor = byteArrayOf(4, 0, 4, 0, 23, 0, 0, 0, 16, 0)
    private val button = byteArrayOf(4, 0, 4, 0, 9, 0, 13, 2)
    private fun record(bytes: ByteArray) =
        sensor + byteArrayOf(bytes.size.toByte(), (bytes.size ushr 8).toByte()) + bytes

    @Test fun longReportsSurviveEverySplitAndTheReadBufferCanBeReusedImmediately() {
        val frame = record(ByteArray(3_117) { (it % 251).toByte() })
        val scratch = ByteArray(frame.size + 10)
        for (cut in 1 until frame.size) {
            frame.copyInto(scratch, 0, 0, cut)
            input.accept(scratch, cut)
            assertTrue(reports.isEmpty())
            frame.copyInto(scratch, 0, cut)
            input.accept(scratch, frame.size - cut)
            scratch.fill(0)
            assertArrayEquals("cut $cut", frame, reports.single())
            reports.clear()
        }
        assertEquals(0, invalid)
    }

    @Test fun multipleReportsCanShareReadsFromOneByteUpToTheOriginalBufferSize() {
        val random = Random(914)
        val frames = List(60) { record(random.nextBytes(random.nextInt(0, 1_400))) } +
            record(ByteArray(0)) + record(random.nextBytes(16_384))
        val data = frames.fold(byteArrayOf()) { prefix, next -> prefix + next }
        for (size in listOf(1, 2, 5, 6, 11, 12, 13, 63, 128, 1_024)) {
            val scratch = ByteArray(size)
            for (offset in data.indices step size) {
                val count = minOf(size, data.size - offset)
                data.copyInto(scratch, 0, offset, offset + count)
                input.accept(scratch, count)
            }
            assertEquals("read size $size", frames.size, reports.size)
            reports.forEachIndexed { index, actual -> assertArrayEquals(frames[index], actual) }
            reports.clear()
        }
        assertEquals(0, invalid)
    }

    @Test fun unrelatedControlOrAudioMessagesAreNeverScannedForEmbeddedReports() {
        val ordinary = byteArrayOf(4, 0, 4, 0, 88, 0) + record(byteArrayOf(1, 2)) + button
        input.accept(ordinary, ordinary.size)
        assertArrayEquals(ordinary, reports.single())
        val report = record(button + sensor)
        input.accept(report, report.size)
        assertEquals(2, reports.size)
        assertArrayEquals(report, reports.last())
        assertEquals(0, invalid)
    }

    @Test fun aControlMessageCanStartExactlyAtTheEndOfACoalescedSensorReport() {
        val reading = record(button + sensor)
        val combined = reading + button
        input.accept(combined, combined.size)
        assertEquals(2, reports.size)
        assertArrayEquals(reading, reports.first())
        assertArrayEquals(button, reports.last())
        assertEquals(0, invalid)
    }

    @Test fun aNewMessageReplacesAnUnfinishedReportAtAnyOffset() {
        val frame = record(ByteArray(55) { 17 })
        for (cut in 1 until frame.size) {
            input.accept(frame, cut)
            input.accept(button, button.size)
            assertArrayEquals(button, reports.single())
            reports.clear()
            input.accept(frame, cut)
            input.accept(frame, frame.size)
            assertArrayEquals(frame, reports.single())
            reports.clear()
        }
        assertEquals(2 * (frame.size - 1), invalid)
    }

    @Test fun timeLimitStartsAtTheFirstByteAndOnlyAppliesToPendingFragments() {
        val frame = record(byteArrayOf(1, 2, 3))
        input.accept(frame, 1)
        now += 1_000
        input.accept(frame.copyOfRange(1, 12), 11)
        now += 1_000
        input.accept(frame.copyOfRange(12, frame.size), 3)
        assertTrue(reports.isEmpty())
        assertEquals(1, invalid)
        input.accept(frame, 12)
        now += 1_999
        input.accept(frame.copyOfRange(12, frame.size), 3)
        assertArrayEquals(frame, reports.single())
        input.accept(frame, 3)
        now += 60_000
        input.accept(button, button.size)
        assertArrayEquals(button, reports.last())
        assertEquals(2, invalid)
    }

    @Test fun malformedLengthsAndAbandonedConnectionsDoNotPoisonNewReads() {
        val large = sensor + byteArrayOf(-1, -1)
        val frame = record(byteArrayOf(1, 2, 3))
        input.accept(large, large.size)
        input.accept(large, 7)
        input.accept(large.copyOfRange(7, large.size), 5)
        assertEquals(2, invalid)
        input.accept(frame, 12)
        now += 2_000
        input.accept(frame.copyOfRange(12, frame.size), 3)
        assertTrue(reports.isEmpty())
        input.accept(frame, 11)
        val replacement = reader()
        replacement.accept(frame, frame.size)
        assertArrayEquals(frame, reports.last())
        assertEquals(1, reports.count { it.contentEquals(frame) })
    }
}
