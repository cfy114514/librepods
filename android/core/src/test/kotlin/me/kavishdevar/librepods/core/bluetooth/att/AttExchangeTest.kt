package me.kavishdevar.librepods.core.bluetooth.att

import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import me.kavishdevar.librepods.core.devices.AirPodsModel
import me.kavishdevar.librepods.data.decodeHearingSettings
import me.kavishdevar.librepods.data.encodeHearingSettings
import me.kavishdevar.librepods.data.withLevels
import org.junit.Assert.*
import org.junit.Test

class AttExchangeTest {
    private val loud = ATTHandle.LOUD_SOUND_REDUCTION
    private val custom = ATTHandle.TRANSPARENCY
    private val aid = ATTHandle.HEARING_AID
    private val off = byteArrayOf(0)
    private val on = byteArrayOf(1)

    private open class Fake(vararg replies: ByteArray) : AttChannel {
        val writes = mutableListOf<ByteArray>()
        val responses = ArrayDeque(replies.toList())
        var closes = 0
        override fun connect() {}
        override fun close() { closes++ }
        override fun send(request: ByteArray) { writes += request }
        override fun receive(buffer: ByteArray): Int {
            val data = responses.removeFirstOrNull() ?: return -1
            data.copyInto(buffer)
            return data.size
        }
    }

    @Test fun shortReadIgnoresNotificationsAndCloses() = runBlocking {
        val channel = Fake(byteArrayOf(0x1b, 0x18, 0, 1), byteArrayOf(0x0b, 1))
        val result = AttExchange { channel }.exchange(loud, null, null) { true }
        assertFalse(result.verifiedWrite)
        assertEquals(AttStatus.READY, result.status)
        assertArrayEquals(on, result.bytes())
        assertArrayEquals(byteArrayOf(0x0a, 0x1b, 0), channel.writes.single())
        assertEquals(1, channel.closes)
    }

    @Test fun writeRequiresFreshBaselineAcknowledgementAndReadback() = runBlocking {
        val channel = Fake(byteArrayOf(11, 0), byteArrayOf(19), byteArrayOf(11, 1))
        val result = AttExchange { channel }.exchange(loud, off, on) { true }
        assertTrue(result.verifiedWrite)
        assertEquals(AttStatus.READY, result.status)
        assertEquals(listOf(10, 18, 10), channel.writes.map { it.first().toInt() })
        assertArrayEquals(byteArrayOf(18, 27, 0, 1), channel.writes[1])
        assertArrayEquals(on, result.bytes())
        assertEquals(1, channel.closes)
    }

    @Test fun staleOrUnconfirmedWriteIsNotReportedAsApplied() = runBlocking {
        val changed = Fake(byteArrayOf(11, 1))
        assertEquals(AttStatus.CHANGED, AttExchange { changed }.exchange(loud, off, on) { true }.status)
        assertEquals(1, changed.writes.size)
        for (reply in listOf(byteArrayOf(1, 18, 27, 0, 5), byteArrayOf(19, 1), byteArrayOf(11), byteArrayOf(19))) {
            val channel = Fake(byteArrayOf(11, 0), reply, byteArrayOf(11, 0))
            val result = AttExchange { channel }.exchange(loud, off, on) { true }
            assertEquals(AttStatus.UNVERIFIED, result.status)
            assertFalse(result.verifiedWrite)
            assertNull(result.bytes())
            assertEquals(1, channel.closes)
        }
    }

    @Test fun aNoOpConfirmsTheBaselineWithoutClaimingItWroteAnything() = runBlocking {
        val channel = Fake(byteArrayOf(11, 0))
        val result = AttExchange { channel }.exchange(loud, off, off) { true }
        assertEquals(AttStatus.READY, result.status)
        assertFalse(result.verifiedWrite)
        assertEquals(1, channel.writes.size)
    }

    @Test fun invalidInputAndExpiredAccessCannotSend() = runBlocking {
        val blocked = AttExchange { error("must not open a socket") }
        assertEquals(AttStatus.UNAVAILABLE, blocked.exchange(loud, null, null) { false }.status)
        assertEquals(AttStatus.UNVERIFIED, blocked.exchange(loud, off, byteArrayOf(2)) { true }.status)
        val channel = Fake(byteArrayOf(11, 0))
        val result = AttExchange { channel }.exchange(loud, off, on) { channel.writes.isEmpty() }
        assertEquals(AttStatus.UNVERIFIED, result.status)
        assertEquals(1, channel.writes.size)
    }

    @Test fun timeoutInterruptsBlockingReadAndReconnectUsesAnotherChannel() = runBlocking {
        val entered = CountDownLatch(1)
        val stopped = CountDownLatch(1)
        val slow = object : Fake() {
            override fun receive(buffer: ByteArray): Int {
                entered.countDown()
                stopped.await(3, TimeUnit.SECONDS)
                return -1
            }
            override fun close() { super.close(); stopped.countDown() }
        }
        val next = Fake(byteArrayOf(11, 1))
        val channels = ArrayDeque(listOf(slow, next))
        val manager = AttExchange { channels.removeFirst() }
        val first = async(Dispatchers.Default) { manager.exchange(loud, null, null, 250) { true } }
        assertTrue(entered.await(2, TimeUnit.SECONDS))
        assertTrue(stopped.await(2, TimeUnit.SECONDS))
        assertEquals(AttStatus.UNAVAILABLE, first.await().status)
        assertEquals(1, slow.closes)
        assertArrayEquals(on, manager.exchange(loud, null, null) { true }.bytes())
        assertEquals(1, next.closes)
    }

    @Test fun refuseUnknownModelsAndKeepProOneTransparency() {
        for (handle in ATTHandle.entries) {
            assertFalse(handle.supportedBy(AirPodsModel.UNKNOWN))
            assertFalse(handle.supportedBy(AirPodsModel.AIRPODS_5))
            assertFalse(handle.supportedBy(AirPodsModel.AIRPODS_5_WCC))
        }
        assertTrue(custom.supportedBy(AirPodsModel.AIRPODS_PRO_1))
        assertFalse(aid.supportedBy(AirPodsModel.AIRPODS_PRO_1))
        assertTrue(aid.supportedBy(AirPodsModel.AIRPODS_PRO_2_USBC))
    }

    @Test fun truncationNonfiniteAndWrongCharacteristicAreRejected() {
        for (size in 0 until 100) {
            assertNull(decodeHearingSettings(custom, ByteArray(size)))
            assertNull(decodeHearingSettings(aid, ByteArray(size)))
        }
        assertNull(decodeHearingSettings(aid, ByteArray(104)))
        assertNull(decodeHearingSettings(custom, ByteArray(103)))
        val corrupt = ByteBuffer.allocate(104).order(ByteOrder.LITTLE_ENDIAN)
        corrupt.putFloat(4, Float.NaN)
        assertNull(decodeHearingSettings(custom, corrupt.array()))
        assertNull(decodeHearingSettings(custom, aidFrame()))
    }

    private fun aidFrame() = byteArrayOf(2, 2, 0x64, 0) + ByteArray(100) + byteArrayOf(22, 33)

    private fun ByteArray.thresholds(left: Float, right: Float): ByteArray =
        copyOf().also {
            val values = ByteBuffer.wrap(it).order(ByteOrder.LITTLE_ENDIAN)
            values.putFloat(4, left)
            values.putFloat(52, right)
        }

    private fun reply(value: ByteArray) = byteArrayOf(0x0b) + value

    @Test fun localMediaImportGetsOnlySixteenLevelsFromOneRead() = runBlocking {
        val raw = aidFrame()
        val values = ByteBuffer.wrap(raw).order(ByteOrder.LITTLE_ENDIAN)
        for (band in 0..7) {
            values.putFloat(4 + 4 * band, band.toFloat())
            values.putFloat(52 + 4 * band, (8 + band).toFloat())
        }
        val channel = Fake(reply(raw))
        assertEquals(List(16) { it.toFloat() }, AttExchange { channel }.readHearingLevels { true })
        assertArrayEquals(byteArrayOf(0x0a, 0x2a, 0), channel.writes.single())
        assertEquals(1, channel.closes)
    }

    @Test fun localMediaImportRejectsStaleAccessAndIncompleteProfiles() = runBlocking {
        assertNull(AttExchange { error("No connection expected") }.readHearingLevels { false })
        for (value in listOf(aidFrame().copyOf(103), aidFrame().thresholds(2f, Float.NaN))) {
            val channel = Fake(reply(value))
            assertNull(AttExchange { channel }.readHearingLevels { true })
            assertArrayEquals(byteArrayOf(0x0a, 0x2a, 0), channel.writes.single())
        }
        val channel = Fake(reply(aidFrame()))
        assertNull(AttExchange { channel }.readHearingLevels { channel.closes == 0 })
    }

    @Test fun anAcknowledgedAudiogramCanAppearOneEarAtATimeWithoutASecondWrite() = runBlocking {
        val original = aidFrame()
        val edited = original.thresholds(10f, 25f)
        val channel = Fake(
            reply(original), byteArrayOf(0x13), reply(original),
            reply(original.thresholds(10f, 0f)), reply(edited)
        )
        val result = AttExchange { channel }.exchange(aid, original, edited) { true }
        assertTrue(result.verifiedWrite)
        assertArrayEquals(edited, result.bytes())
        assertEquals(listOf(10, 18, 10, 10, 10), channel.writes.map { it.first().toInt() })
        assertArrayEquals(byteArrayOf(18, 42, 0) + edited, channel.writes[1])
        assertEquals(1, channel.closes)
    }

    @Test fun anAudiogramReadbackMustAlsoMatchUntouchedFieldsAndHasABoundedBudget() = runBlocking {
        val original = aidFrame()
        val edited = original.thresholds(10f, 25f)
        val different = edited.copyOf().apply { this[lastIndex] = 11 }
        val channel = Fake(reply(original), byteArrayOf(0x13), *Array(10) { reply(different) })
        val result = AttExchange { channel }.exchange(aid, original, edited) { true }
        assertEquals(AttStatus.UNVERIFIED, result.status)
        assertNull(result.bytes())
        assertFalse(result.verifiedWrite)
        assertEquals(1, channel.writes.count { it.first().toInt() == 18 })
        assertTrue(channel.writes.size in 3..6)
        assertEquals(1, channel.closes)
    }

    @Test fun aReadbackTimeoutOrInvalidFrameCannotCauseAnotherWrite() = runBlocking {
        val original = aidFrame()
        val edited = original.thresholds(10f, 25f)
        for (bad in listOf(reply(original), reply(original.copyOf(77)), byteArrayOf(1, 10, 42, 0, 5))) {
            val channel = Fake(reply(original), byteArrayOf(0x13), bad, reply(edited))
            val deadline = if (bad.contentEquals(reply(original))) 200L else 4_000L
            val result = AttExchange { channel }.exchange(aid, original, edited, deadline) { true }
            assertEquals(AttStatus.UNVERIFIED, result.status)
            assertEquals(listOf(10, 18, 10), channel.writes.map { it.first().toInt() })
            assertEquals(1, channel.closes)
        }
    }

    @Test fun aNewSessionCannotFinishOrReceiveThePreviousWrite() = runBlocking {
        val original = aidFrame()
        val edited = original.thresholds(10f, 25f)
        val rechecking = CountDownLatch(1)
        val old = object : Fake(reply(original), byteArrayOf(0x13), reply(original), reply(edited)) {
            override fun receive(buffer: ByteArray): Int = super.receive(buffer).also {
                if (writes.size == 3) rechecking.countDown()
            }
        }
        val fresh = Fake(reply(edited))
        val channels = ArrayDeque(listOf(old, fresh))
        val transport = AttExchange { channels.removeFirst() }
        val result = async(Dispatchers.Default) { transport.exchange(aid, original, edited) { true } }
        assertTrue(rechecking.await(2, TimeUnit.SECONDS))
        transport.disconnect()
        assertEquals(AttStatus.READY, transport.exchange(aid, null, null) { true }.status)
        assertEquals(AttStatus.UNVERIFIED, result.await().status)
        assertEquals(listOf(10, 18, 10), old.writes.map { it.first().toInt() })
        assertEquals(listOf(10), fresh.writes.map { it.first().toInt() })
        assertEquals(1, old.closes)
        assertEquals(1, fresh.closes)
    }

    @Test fun editingOneValueLeavesAllOtherWordsAndFirmwareBytesIntact() {
        for (handle in listOf(aid, custom)) {
            val raw = if (handle == aid) aidFrame() else ByteArray(109)
            val words = ByteBuffer.wrap(raw).order(ByteOrder.LITTLE_ENDIAN)
            if (handle == custom) words.putFloat(0, -0f)
            words.putFloat(4, 120f) // An existing band outside the editor's input range.
            words.putFloat(44, -0f)
            words.putFloat(52, 13.4567f)
            words.putFloat(92, -0f)
            words.putFloat(100, 0.123f)
            val profile = checkNotNull(decodeHearingSettings(handle, raw))
            val draft = profile.copy(left = profile.left.copy(tone = 0.375f))
            val expected = raw.copyOf()
            ByteBuffer.wrap(expected).order(ByteOrder.LITTLE_ENDIAN).putFloat(40, 0.375f)
            assertArrayEquals(expected, encodeHearingSettings(handle, raw, draft))
        }
    }

    @Test fun retainExistingOutOfRangeBandsButRejectNewOutOfRangeInputs() {
        val raw = aidFrame()
        ByteBuffer.wrap(raw).order(ByteOrder.LITTLE_ENDIAN).putFloat(4, -10f)
        val profile = checkNotNull(decodeHearingSettings(aid, raw))
        for (value in listOf(-0.1f, 100.01f, Float.NaN, Float.NEGATIVE_INFINITY)) {
            val draft = profile.copy(right = profile.right.copy(eq = profile.right.eq.copyOf().apply { set(7, value) }))
            assertNull(encodeHearingSettings(aid, raw, draft))
        }
        val draft = profile.copy(right = profile.right.copy(eq = FloatArray(8) { 100f }))
        val saved = checkNotNull(decodeHearingSettings(aid, checkNotNull(encodeHearingSettings(aid, raw, draft))))
        assertEquals(-10f, saved.left.eq.first())
        assertTrue(saved.right.eq.all { it == 100f })
    }

    @Test fun preserveDistinctEarsAndFirmwareDataWithoutMutatingInput() {
        val original = aidFrame()
        ByteBuffer.wrap(original).order(ByteOrder.LITTLE_ENDIAN).putFloat(52, 17.5f)
        val snapshot = original.copyOf()
        val profile = checkNotNull(decodeHearingSettings(aid, original))
        val draft = profile.withLevels(0.4f, 0.6f)
        val encoded = checkNotNull(encodeHearingSettings(aid, original, draft))
        assertArrayEquals(snapshot, original)
        assertArrayEquals(byteArrayOf(22, 33), encoded.takeLast(2).toByteArray())
        val saved = checkNotNull(decodeHearingSettings(aid, encoded))
        assertEquals(0f, saved.left.eq[0])
        assertEquals(17.5f, saved.right.eq[0])
        assertEquals(0.4f, saved.netAmplification, 0.001f)
        assertEquals(0.6f, saved.balance, 0.001f)
        assertNull(encodeHearingSettings(aid, original, draft.copy(left = draft.left.copy(eq = FloatArray(7)))))
    }

    @Test fun transparencyRoundTripsBothFirmwareFormats() {
        for (size in listOf(100, 104, 111)) {
            val frame = ByteArray(size)
            val profile = checkNotNull(decodeHearingSettings(custom, frame))
            val encoded = checkNotNull(encodeHearingSettings(custom, frame, profile.copy(enabled = true)))
            assertEquals(size, encoded.size)
            assertTrue(checkNotNull(decodeHearingSettings(custom, encoded)).enabled)
            assertFalse(profile.enabled)
            assertEquals(size == 100, profile.ownVoiceAmplification == null)
        }
    }
}
