package me.kavishdevar.librepods.audio

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Offline reduction of steady background noise in voice recordings. Estimate
 * the quiet spectrum from at most 64 windows spread over the take, not from
 * a presumed silent opening. Each channel has independent gain and overlap.
 *
 * A sine window on analysis and synthesis with 50% overlap gives unity gain
 * for unmodified bins. The first half-window primes the filter; pushing zero
 * frames flushes the final block without adding padding to the file.
 */
internal class RecordingNoiseFilter(private val format: RecordingFormat) {
    companion object {
        // A 40–80 ms window resolves low voices. Keep a power of two for the FFT.
        private fun hop(rate: Int) = Integer.highestOneBit(rate / 25).coerceIn(256, 4096)

        // Short clips have fewer than eight windows to estimate the background.
        fun supports(format: RecordingFormat, frames: Long) = frames >= 16 * hop(format.rate)
    }

    val blockFrames = hop(format.rate)
    private val size = 2 * blockFrames
    private val bins = blockFrames + 1
    private val window = DoubleArray(size) { sin(PI * (it + 0.5) / size) }
    private val fft = Spectrum(size)
    private val output = ByteArray(blockFrames * format.frameBytes)
    private val channels = Array(format.channels) { Channel() }
    private val release = 1.0 - kotlin.math.exp(-blockFrames / (format.rate * 0.040))
    private var previousFrames = 0

    fun analyze(total: Long, read: (Long, ByteArray) -> Unit) {
        val count = minOf(total / size, 64L).toInt()
        if (!supports(format, total)) return
        val spectra = Array(format.channels) { Array(bins) { FloatArray(count) } }
        val pcm = ByteArray(size * format.frameBytes)
        repeat(count) { index ->
            // Stagger windows within non-overlapping slices so periodic sounds
            // don't always land at the same point of every sampled window.
            val first = total * index / count
            val slack = total * (index + 1) / count - first - size
            read(first + slack * (index * 39 % 64) / 64, pcm)
            for (lane in channels.indices) {
                var sum = 0.0
                for (i in 0 until size) {
                    val sample = pcm.sample(i * format.frameBytes + 2 * lane).toDouble()
                    fft.real[i] = sample
                    sum += sample
                }
                // Keep the DC offset out of the gain calculation. Scaling it
                // differently across windows can turn it into an audible click.
                val mean = sum / size
                channels[lane].offset += mean / count
                for (i in 0 until size) fft.real[i] = (fft.real[i] - mean) * window[i]
                fft.analyze()
                for (i in 0 until bins) spectra[lane][i][index] = fft.raw(i).toFloat()
            }
        }
        for (lane in channels.indices) estimate(spectra[lane], channels[lane].threshold)
    }

    private fun estimate(spectra: Array<FloatArray>, threshold: DoubleArray) {
        val count = spectra.first().size
        val energy = DoubleArray(count)
        val speechBand = (350 * size / format.rate)..(3800 * size / format.rate)
        val levels = FloatArray(count)
        // Use the lower fifth of the power at each frequency. Average adjacent
        // bins in the same way as the gain calculation in the streaming pass.
        for (i in spectra.indices) {
            val left = spectra[maxOf(0, i - 1)]
            val right = spectra[minOf(bins - 1, i + 1)]
            val own = spectra[i]
            for (j in own.indices) {
                levels[j] = (left[j] + 2 * own[j] + right[j]) * 0.25f
                if (i in speechBand) energy[j] += levels[j].toDouble()
            }
            levels.sort()
            threshold[i] = levels[count / 5] * 3.0
        }

        // Only trust narrow background peaks (e.g. hum) if the recording
        // has distinct pauses in the speech band, roughly 17–20 dB down.
        energy.sort()
        val ratio = energy[count / 8] / (energy[7 * count / 8] + 1e-9)
        if (ratio <= 0.01) return
        val trust = (2.0 - ratio * 100).coerceAtLeast(0.0)

        // With continuous speech a harmonic can be present in every frame.
        // Limit its subtraction by the quiet bins within 300 Hz on either side.
        // Use unsmoothed bins here to resolve closely spaced low harmonics.
        val floor = DoubleArray(bins) { i ->
            spectra[i].sort()
            spectra[i][count / 5].toDouble()
        }
        val radius = 300 * size / format.rate
        val local = DoubleArray(2 * radius + 1)
        for (i in threshold.indices) {
            val start = maxOf(i - radius, 0)
            val end = minOf(i + radius + 1, bins)
            floor.copyInto(local, 0, start, end)
            local.sort(0, end - start)
            val cap = local[(end - start) / 6] * 8.0
            threshold[i] = minOf(threshold[i], cap + trust * threshold[i])
        }
    }

    fun push(pcm: ByteArray, frames: Int, emit: (ByteArray, Int) -> Unit) {
        for (lane in channels.indices) channels[lane].apply(pcm, frames, lane)
        if (previousFrames > 0) emit(output, previousFrames)
        previousFrames = frames
    }

    private inner class Channel {
        val threshold = DoubleArray(bins)
        var offset = 0.0
        private val input = DoubleArray(blockFrames)
        private val overlap = DoubleArray(blockFrames)
        private val energy = DoubleArray(bins)
        private val gain = DoubleArray(bins) { 1.0 }

        fun apply(pcm: ByteArray, frames: Int, lane: Int) {
            val alignment = format.frameBytes
            for (i in input.indices) {
                fft.real[i] = input[i] * window[i]
                input[i] = if (i < frames) pcm.sample(i * alignment + 2 * lane) - offset else 0.0
                fft.real[i + blockFrames] = input[i] * window[i + blockFrames]
            }
            fft.analyze()
            for (i in gain.indices) {
                val power = fft.power(i)
                energy[i] += release * (power - energy[i])
                // Protect onsets. Limit attenuation to 12 dB and smooth gain over
                // time and frequency to avoid isolated whistles between syllables.
                val level = max(energy[i], power * 0.55)
                val target = sqrt(max(0.0625, 1.0 - threshold[i] / (level + 1e-9)))
                gain[i] += (target - gain[i]) * if (target > gain[i]) 0.90 else release
            }
            for (i in gain.indices) {
                val value = smoothed(gain, i)
                fft.scale(i, value)
                if (i > 0 && i < blockFrames) fft.scale(size - i, value)
            }
            fft.synthesize()
            for (i in input.indices) {
                output.setSample(i * alignment + 2 * lane, fft.real[i] * window[i] + overlap[i] + offset)
                overlap[i] = fft.real[i + blockFrames] * window[i + blockFrames]
            }
        }
    }
}

private fun smoothed(values: DoubleArray, i: Int): Double {
    val left = values[maxOf(0, i - 1)]
    val right = values[minOf(values.lastIndex, i + 1)]
    return (left + 2 * values[i] + right) * 0.25
}

/** In-place radix-2 transform. Reuse twiddles, permutation and scratch across
 * the entire recording. The inverse uses conjugation and a single scale. */
private class Spectrum(private val size: Int) {
    val real = DoubleArray(size)
    private val imag = DoubleArray(size)
    private val energy = DoubleArray(size / 2 + 1)
    private val reverse = IntArray(size) { Integer.reverse(it) ushr (32 - Integer.numberOfTrailingZeros(size)) }
    private val cosine = DoubleArray(size / 2) { cos(2 * PI * it / size) }
    private val sine = DoubleArray(size / 2) { -sin(2 * PI * it / size) }

    fun analyze() {
        imag.fill(0.0)
        transform()
        for (i in energy.indices) energy[i] = real[i] * real[i] + imag[i] * imag[i]
    }

    fun raw(bin: Int) = energy[bin]

    fun power(bin: Int) = smoothed(energy, bin)

    fun scale(bin: Int, gain: Double) {
        real[bin] *= gain
        imag[bin] *= gain
    }

    fun synthesize() {
        for (i in imag.indices) imag[i] = -imag[i]
        transform()
        for (i in real.indices) real[i] /= size.toDouble()
    }

    private fun transform() {
        for (i in reverse.indices) {
            val j = reverse[i]
            if (j <= i) continue
            val re = real[i]
            val im = imag[i]
            real[i] = real[j]
            imag[i] = imag[j]
            real[j] = re
            imag[j] = im
        }
        var half = 1
        while (half < size) {
            val stride = size / (half * 2)
            var start = 0
            while (start < size) {
                var twiddle = 0
                for (i in start until start + half) {
                    val j = i + half
                    val re = real[j] * cosine[twiddle] - imag[j] * sine[twiddle]
                    val im = real[j] * sine[twiddle] + imag[j] * cosine[twiddle]
                    real[j] = real[i] - re
                    imag[j] = imag[i] - im
                    real[i] += re
                    imag[i] += im
                    twiddle += stride
                }
                start += half * 2
            }
            half *= 2
        }
    }
}
