package me.kavishdevar.librepods.audio

import java.io.ByteArrayOutputStream
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.log10
import kotlin.math.sin
import kotlin.random.Random
import org.junit.Assert.*
import org.junit.Test

class RecordingNoiseFilterTest {
    private val rates = listOf(8_000, 16_000, 24_000, 44_100, 48_000, 64_000, 96_000, 192_000)

    private fun filter(data: ByteArray, format: RecordingFormat, analyze: Boolean): ByteArray {
        val filter = RecordingNoiseFilter(format)
        val stride = format.frameBytes
        if (analyze) filter.analyze(data.size.toLong() / stride) { first, dest ->
            val offset = (first * stride).toInt()
            data.copyInto(dest, 0, offset, offset + dest.size)
        }
        val output = ByteArrayOutputStream()
        val emit = { block: ByteArray, frames: Int -> output.write(block, 0, stride * frames) }
        val block = ByteArray(filter.blockFrames * stride)
        var position = 0
        while (position < data.size) {
            val bytes = minOf(data.size - position, block.size)
            data.copyInto(block, 0, position, position + bytes)
            filter.push(block, bytes / stride, emit)
            position += bytes
        }
        filter.push(block, 0, emit)
        return output.toByteArray()
    }

    @Test fun unmodifiedSpectrumRoundTripsEverySampleAndTheFinalPartialWindow() {
        val random = Random(636)
        for (rate in rates) for (channels in 1..2) {
            val format = RecordingFormat(rate, channels)
            val hop = RecordingNoiseFilter(format).blockFrames
            for (frames in listOf(1, 2, hop - 1, hop, hop + 1, hop * 5, hop * 5 + 3)) {
                val input = random.nextBytes(frames * format.frameBytes)
                assertArrayEquals("$format frames=$frames", input, filter(input, format, analyze = false))
            }
        }
    }

    @Test fun sustainedHarmonicsAreNotMistakenForTheNoiseFloor() {
        for (rate in rates) {
            val input = ByteArray(rate * 4)
            val random = Random(rate)
            fun voiced(i: Int): Double {
                val t = 2 * PI * i / rate
                return 6300 * sin(163 * t) + 4700 * sin(326 * t) + 2600 * sin(489 * t) + 1800 * sin(1141 * t)
            }
            repeat(rate) { i ->
                input.setSample(i * 4, 6100 * sin(631 * 2 * PI * i / rate))
                input.setSample(i * 4 + 2, voiced(i) + random.nextDouble(-1100.0, 1100.0))
            }
            val output = filter(input, RecordingFormat(rate, 2), analyze = true)
            for (lane in 0..1) {
                var power = 0.0
                var projection = 0.0
                for (i in rate / 5 until 4 * rate / 5) {
                    val offset = i * 4 + lane * 2
                    val clean = if (lane == 0) input.sample(offset).toDouble() else voiced(i)
                    power += clean * clean
                    projection += clean * output.sample(offset)
                }
                val gain = 20 * log10(projection / power)
                val report = "rate=$rate lane=$lane sustained dB=$gain"
                println(report)
                assertTrue(report, gain in (if (lane == 0) -0.35 else -1.0)..0.1)
            }
        }
    }

    @Test fun aLowVoiceWithNoSilentGapKeepsItsFundamentalAndOvertones() {
        for (rate in listOf(12_000, 22_050, 48_000, 64_000, 192_000)) {
            val input = ByteArray(2 * rate)
            repeat(rate) { i ->
                val t = i.toDouble() / rate
                val phase = 2 * PI * 82.5 * (t - 0.04 * cos(12 * t) / 12.0)
                var sample = 0.0
                for (h in 1..18) sample += 7000 * sin(phase * h + cos(1.5 * h)) / h
                input.setSample(2 * i, sample)
            }
            val output = filter(input, RecordingFormat(rate, 1), analyze = true)
            var power = 0.0
            var error = 0.0
            for (i in rate / 10 until rate * 9 / 10) {
                val sample = input.sample(i * 2).toDouble()
                val difference = sample - output.sample(i * 2)
                power += sample * sample
                error += difference * difference
            }
            val distortion = 10 * log10(error / power)
            assertTrue("rate=$rate low voice error dB=$distortion", distortion < -20.0)
        }
    }

    @Test fun steadyHumIsReducedWhenThereAreClearPauses() {
        val rate = 64_000
        val input = ByteArray(4 * rate)
        fun pause(i: Int) = (i * 2 % rate) >= rate / 2
        repeat(input.size / 2) { i ->
            val t = 2 * PI * i / rate
            val speech = if (pause(i)) 0.0 else 4300 * sin(609 * t) + 3400 * sin(1624 * t)
            input.setSample(2 * i, speech + 1400 * sin(120 * t))
        }
        val output = filter(input, RecordingFormat(rate, 1), analyze = true)
        var before = 0.0
        var after = 0.0
        for (i in 0 until input.size / 2) {
            if (i * 2 % rate !in (rate * 7 / 10)..(rate * 9 / 10)) continue
            val x = input.sample(i * 2).toDouble()
            val y = output.sample(i * 2).toDouble()
            before += x * x
            after += y * y
        }
        val change = 10 * log10(after / before)
        assertTrue("hum dB=$change", change < -6.0)
    }

    @Test fun silentChannelCannotInheritSignalFromItsNeighbor() {
        for (rate in rates) {
            val format = RecordingFormat(rate, 2)
            val random = Random(rate)
            val input = ByteArray(rate * 4)
            repeat(rate) { input.setSample(it * 4, random.nextDouble(-14_000.0, 14_000.0)) }
            val output = filter(input, format, analyze = true)
            assertEquals(input.size, output.size)
            assertTrue(output.any { it.toInt() != 0 })
            repeat(rate) { assertEquals(0, output.sample(it * 4 + 2)) }
        }
    }

    @Test fun evenTheLargestStereoTakeUsesAtMost64NonOverlappingReadsWithinTheFile() {
        val format = RecordingFormat(192_000, 2)
        val filter = RecordingNoiseFilter(format)
        val total = (0xffff_ffffL - 36L) / format.frameBytes
        var end = 0L
        var reads = 0
        filter.analyze(total) { first, buffer ->
            assertTrue(first >= end)
            end = first + buffer.size / format.frameBytes
            assertTrue(end <= total)
            reads++
        }
        assertEquals(64, reads)
        assertTrue(end > total * 98 / 100)
    }

    @Test fun steadyNoiseFallsDuringPausesWithoutSuppressingSpeechBandBursts() {
        for (rate in rates) {
            val random = Random(987)
            val input = ByteArray(rate * 4)
            val samples = input.size / 2
            fun phase(i: Int) = (i * 4 % rate).toDouble() / rate
            // Synthetic speech-band partials alternate with stationary broadband noise alone.
            fun clean(i: Int): Double {
                if (phase(i) >= 0.50) return 0.0
                val t = 2 * PI * i / rate
                return 6000 * sin(t * 610) + 3700 * sin(t * 1410) + 1700 * sin(t * 2310)
            }
            repeat(samples) { input.setSample(it * 2, clean(it) + random.nextDouble(-900.0, 900.0)) }
            val output = filter(input, RecordingFormat(rate, 1), analyze = true)
            var quietIn = 0.0
            var quietOut = 0.0
            var speechIn = 0.0
            var speechOut = 0.0
            var errorIn = 0.0
            var errorOut = 0.0
            repeat(samples) { i ->
                val before = input.sample(i * 2).toDouble()
                val after = output.sample(i * 2).toDouble()
                if (phase(i) in 0.76..0.90) {
                    quietIn += before * before
                    quietOut += after * after
                }
                if (phase(i) in 0.12..0.38) {
                    val speech = clean(i)
                    speechIn += speech * speech
                    speechOut += after * speech
                    errorIn += (before - speech) * (before - speech)
                    errorOut += (after - speech) * (after - speech)
                }
            }
            val quiet = 10 * log10(quietOut / quietIn)
            val speech = 20 * log10(speechOut / speechIn)
            val error = 10 * log10(errorOut / errorIn)
            val report = "rate=$rate pause dB=$quiet signal dB=$speech voiced error dB=$error"
            println(report)
            assertTrue(report, quiet < -5.0)
            assertTrue(report, speech in -1.0..0.2)
            assertTrue(report, error < -1.0)
        }
    }
}
