package me.kavishdevar.librepods.data

import java.nio.ByteBuffer
import java.nio.ByteOrder
import org.junit.Assert.*
import org.junit.Test

class HearingSettingsEncodingTest {
    private val left = FloatArray(8) { it + 1f }
    private val right = FloatArray(8) { -it - 1f }
    private val hearing = HearingSettings(
        HearingChannel(left, -0.5f, 0.25f, true, 0.75f),
        HearingChannel(right, 0.5f, -0.25f, false, 0.25f),
        ownVoiceAmplification = 0.125f
    )
    private val transparency = hearing.copy(enabled = true, ownVoiceAmplification = null)

    // Fixed little-endian vectors from the original encoder's field order.
    private val leftPayload =
        "0000803f0000004000004040000080400000a0400000c0400000e04000000041" +
        "000000bf0000803e0000803f0000403f"
    private val rightPayload =
        "000080bf000000c0000040c0000080c00000a0c00000c0c00000e0c0000000c1" +
        "0000003f000080be000000000000803e"

    private fun hex(value: String) = value.chunked(2).map { it.toInt(16).toByte() }.toByteArray()

    @Test fun hearingAidMatchesLegacyVectorAndPreservesHeaderTailAndSource() {
        val source = ByteArray(106)
        hex("02026000").copyInto(source)
        hex("aa55").copyInto(source, 104)
        val original = source.copyOf()

        val encoded = encodeHearingAidSettings(source, hearing)

        assertArrayEquals(hex("02026400" + leftPayload + rightPayload + "0000003eaa55"), encoded)
        assertArrayEquals(original, source)
    }

    @Test fun shortHearingAidPacketIsNotWritten() {
        assertNull(encodeHearingAidSettings(ByteArray(103), hearing))
    }

    @Test fun transparencyMatchesLegacyVectorWithoutOptionalField() {
        val encoded = encodeTransparencySettings(transparency)
        assertEquals(100, encoded.size)
        assertArrayEquals(hex("0000803f" + leftPayload + rightPayload), encoded)
        assertEquals(transparency, parseTransparencySettingsResponse(encoded))
    }

    @Test fun transparencyPreservesOptionalOwnVoiceFieldAndDisabledFlag() {
        val disabled = transparency.copy(enabled = false, ownVoiceAmplification = 0.125f)
        val encoded = encodeTransparencySettings(disabled)
        assertEquals(104, encoded.size)
        assertArrayEquals(hex("00000000" + leftPayload + rightPayload + "0000003e"), encoded)
        assertEquals(disabled, parseTransparencySettingsResponse(encoded))
    }

    @Test fun channelControlsPreserveRawFloatBitsAndIndependentBoostFlags() {
        val quietNaN = 0x7fc12345
        val encoded = encodeTransparencySettings(transparency.copy(
            left = HearingChannel(left, -0.0f, Float.fromBits(quietNaN), false, Float.NEGATIVE_INFINITY),
            right = HearingChannel(right, Float.MIN_VALUE, 0.0f, true, -0.0f)
        ))
        val words = ByteBuffer.wrap(encoded).order(ByteOrder.LITTLE_ENDIAN).asIntBuffer()
        assertArrayEquals(
            intArrayOf(Int.MIN_VALUE, quietNaN, 0, Float.NEGATIVE_INFINITY.toRawBits()),
            IntArray(4) { words.get(9 + it) }
        )
        assertArrayEquals(
            intArrayOf(Float.MIN_VALUE.toRawBits(), 0, 1f.toRawBits(), Int.MIN_VALUE),
            IntArray(4) { words.get(21 + it) }
        )
    }

    @Test fun roundTripRetainsIndependentLeftAndRightEqualizers() {
        val encoded = encodeHearingAidSettings(ByteArray(104), hearing)!!
        val parsed = parseHearingAidSettingsResponse(encoded)!!
        assertArrayEquals(left, parsed.left.eq, 0f)
        assertArrayEquals(right, parsed.right.eq, 0f)
        assertEquals(-0.5f, parsed.left.amplification, 0f)
        assertEquals(0.5f, parsed.right.amplification, 0f)
        assertEquals(0.125f, parsed.ownVoiceAmplification!!, 0f)
    }
}
