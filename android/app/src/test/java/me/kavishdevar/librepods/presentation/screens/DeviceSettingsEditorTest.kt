package me.kavishdevar.librepods.presentation.screens

import me.kavishdevar.librepods.data.HearingSettings
import me.kavishdevar.librepods.data.encodeHearingAidSettings
import me.kavishdevar.librepods.data.parseHearingAidSettingsResponse
import org.junit.Assert.*
import org.junit.Test

class DeviceSettingsEditorTest {
    private class Fixture {
        var now = 0L
        val writes = mutableListOf<Int>()
        val scheduled = mutableListOf<() -> Unit>()
        val delays = mutableListOf<Long>()
        val editor = DeviceSettingsEditor<Int>(
            schedule = { delay, action ->
                delays += delay
                scheduled += action
                // Keep canceled callbacks to also simulate a callback already queued.
                val cancel: () -> Unit = {}
                cancel
            },
            write = { writes += it },
            nowMillis = { now }
        )
    }

    private val fixture = Fixture()

    @Test fun repeatedDeviceNotificationsAndUneditedPageExitNeverWrite() {
        var displayed = 0
        repeat(100) { value ->
            assertTrue(fixture.editor.applyDeviceUpdate { displayed = value })
        }
        fixture.editor.flush()
        assertEquals(99, displayed)
        assertTrue(fixture.writes.isEmpty())
        assertTrue(fixture.scheduled.isEmpty())
    }

    @Test fun continuousDraggingOnlySendsLatestValueAfterOriginalDebounce() {
        repeat(100) { fixture.editor.userEdited(it) }
        assertTrue(fixture.writes.isEmpty())
        assertTrue(fixture.delays.all { it == 100L })
        fixture.scheduled.forEach { it() }
        assertEquals(listOf(99), fixture.writes)
    }

    @Test fun leavingPageFlushesFinalEditExactlyOnce() {
        fixture.editor.userEdited(1)
        fixture.editor.userEdited(2)
        fixture.editor.flush()
        fixture.scheduled.forEach { it() }
        fixture.editor.flush()
        assertEquals(listOf(2), fixture.writes)
    }

    @Test fun discardDropsAQueuedEditAndSettlingWindow() {
        fixture.editor.userEdited(7)
        fixture.editor.discard()
        fixture.scheduled.forEach { it() }
        assertTrue(fixture.writes.isEmpty())
        assertTrue(fixture.editor.applyDeviceUpdate { })
    }

    @Test fun delayedOrNormalizedEchoCannotReplaceNewerUserDraft() {
        var displayed = 2
        fixture.editor.userEdited(1)
        fixture.now = 2000
        fixture.editor.userEdited(2)
        fixture.now = 3000
        assertFalse(fixture.editor.applyDeviceUpdate { displayed = 1 })
        assertFalse(fixture.editor.applyDeviceUpdate { displayed = 3 })
        assertEquals(2, displayed)
        fixture.editor.flush()
        assertEquals(listOf(2), fixture.writes)
    }

    @Test fun notificationsDoNotExtendSettlingWindowAfterFailedWrite() {
        fixture.editor.userEdited(2)
        fixture.editor.flush()
        fixture.now = 2499
        assertFalse(fixture.editor.applyDeviceUpdate {})
        fixture.now = 2500
        assertTrue(fixture.editor.applyDeviceUpdate {})
        assertEquals(listOf(2), fixture.writes)
    }

    @Test fun normalizedGainAndQuantizedAsymmetricEqEchoCannotChangePendingPacket() {
        val callbacks = mutableListOf<() -> Unit>()
        val packets = mutableListOf<ByteArray>()
        val source = ByteArray(104)
        val form = HearingForm(gain = 0.4f, balance = 0.4f, tone = 0f, ownVoice = 0f,
            leftEq = FloatArray(8) { 0.25f }, rightEq = FloatArray(8) { -0.5f })
        val original = form.settings(HearingPage.Adjustments)
        val latest = original.copy(left = original.left.copy(eq = FloatArray(8) { 0.33333f }))
        var displayed = latest
        val editor = DeviceSettingsEditor<HearingSettings>(
            schedule = { _, action ->
                callbacks += action
                val cancel: () -> Unit = {}
                cancel
            },
            write = { packets += encodeHearingAidSettings(source, it)!! },
            nowMillis = { 0L }
        )
        editor.userEdited(original)
        editor.userEdited(latest)
        val echo = parseHearingAidSettingsResponse(
            encodeHearingAidSettings(source, original.copy(left = original.left.copy(eq = FloatArray(8) { 0.33f })))!!
        )!!
        // The protocol derives average gain from the two sides, changing 0.4 to 0.6.
        assertEquals(0.4f, form.gain, 0f)
        assertEquals(0.6f, echo.netAmplification, 0.00001f)
        assertFalse(editor.applyDeviceUpdate { displayed = echo })
        callbacks.forEach { it() }
        assertEquals(latest, displayed)
        assertEquals(1, packets.size)
        val sent = parseHearingAidSettingsResponse(packets.single())!!
        assertArrayEquals(latest.left.eq, sent.left.eq, 0f)
        assertArrayEquals(latest.right.eq, sent.right.eq, 0f)
        assertEquals(latest.left.amplification, sent.left.amplification, 0f)
        assertEquals(latest.right.amplification, sent.right.amplification, 0f)
    }

    @Test fun hearingPagesKeepTheirChannelAndVoicePolicies() {
        val form = HearingForm(gain = 0.25f, balance = -0.125f, deviceLeftGain = 0.1f, deviceRightGain = 0.2f,
            leftEq = FloatArray(8) { 2f }, rightEq = FloatArray(8) { 3f }, ownVoice = 0.75f, enabled = true)
        val adjustments = form.settings(HearingPage.Adjustments)
        assertEquals(0.375f, adjustments.left.amplification, 0f)
        assertEquals(0.25f, adjustments.right.amplification, 0f)
        assertSame(form.rightEq, adjustments.right.eq)
        assertEquals(0.75f, adjustments.ownVoiceAmplification!!, 0f)

        val hearingTest = form.settings(HearingPage.Test)
        assertEquals(form.deviceLeftGain, hearingTest.left.amplification, 0f)
        assertEquals(form.deviceRightGain, hearingTest.right.amplification, 0f)
        assertSame(form.rightEq, hearingTest.right.eq)

        val transparency = form.settings(HearingPage.Transparency)
        assertTrue(transparency.enabled)
        assertEquals(adjustments.left, transparency.left)
        assertEquals(adjustments.right.amplification, transparency.right.amplification, 0f)
        assertSame(form.leftEq, transparency.right.eq)
        assertNull(transparency.ownVoiceAmplification)
    }
}
