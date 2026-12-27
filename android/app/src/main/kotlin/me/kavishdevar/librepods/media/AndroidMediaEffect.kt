// SPDX-License-Identifier: GPL-3.0-or-later
// Adapted from Howenxiang's librepods-org/librepods#1042 (f28ec991).
package me.kavishdevar.librepods.media

import android.media.audiofx.AudioEffect
import android.media.audiofx.DynamicsProcessing as Dp
import kotlin.math.abs

/** Independent stereo curves with neutral center and LFE on the spatial mixer. */
internal class AndroidMediaEffect(id: Int, curve: MediaCurve) : MediaEffect {
    private var configured: MediaCurve? = null
    private var layoutSize = 0
    private val effect = create(id, curve)

    override fun controlled() = effect.hasControl() && effect.enabled
    override fun update(curve: MediaCurve) = update(effect, curve)
    override fun release() = release(effect)

    private fun equalizer(curve: MediaCurve, side: Int?): Dp.Eq = Dp.Eq(true, true, 8).apply {
        for (i in MediaCurve.edges.indices) {
            setBand(i, Dp.EqBand(true, MediaCurve.edges[i], if (side == null) 0f else curve.gain(side, i)))
        }
    }

    private fun create(id: Int, curve: MediaCurve): Dp {
        require(id > 0)
        val config = Dp.Config.Builder(
            Dp.VARIANT_FAVOR_FREQUENCY_RESOLUTION, 2,
            true, 8, false, 0, false, 0, false
        ).setInputGainAllChannelsTo(0f)
            .setPreEqByChannelIndex(0, equalizer(curve, 0))
            .setPreEqByChannelIndex(1, equalizer(curve, 1))
            .build()
        val effect = Dp(-1, id, config)
        try {
            update(effect, curve)
            check(effect.setEnabled(true) == AudioEffect.SUCCESS && effect.enabled) { "enable" }
            return effect
        } catch (e: Exception) {
            release(effect)
            throw e
        }
    }

    private fun update(effect: Dp, curve: MediaCurve) {
        check(effect.hasControl()) { "control" }
        val channels = effect.channelCount
        check(MixerLayout.supported(channels)) { "layout $channels" }
        val previous = configured?.takeIf { layoutSize == channels }
        if (previous == null) {
            // Establish and verify every channel, including the two neutral
            // channels on a spatial mixer, before enabling the processor.
            val layouts = listOf(equalizer(curve, 0), equalizer(curve, 1), equalizer(curve, null))
            for (channel in 0 until channels) {
                val target = layouts[MixerLayout.side(channels, channel) ?: 2]
                effect.setPreEqByChannelIndex(channel, target)
                val returned = effect.getPreEqByChannelIndex(channel)
                check(returned.isEnabled && returned.bandCount == 8) { "band count" }
                for (i in 0..7) verify(returned.getBand(i), target.getBand(i))
            }
        } else {
            // setPreEqByChannelIndex crosses the audio service for every
            // band. A typical drag needs just one write and its readback.
            val changed = curve.changedBands(previous)
            for (channel in 0 until channels) {
                val side = MixerLayout.side(channels, channel) ?: continue
                for (i in 0..7) {
                    if ((changed and (1 shl (side * 8 + i))) == 0) continue
                    val target = Dp.EqBand(true, MediaCurve.edges[i], curve.gain(side, i))
                    effect.setPreEqBandByChannelIndex(channel, i, target)
                    verify(effect.getPreEqBandByChannelIndex(channel, i), target)
                }
            }
        }
        configured = curve
        layoutSize = channels
    }

    private fun verify(actual: Dp.EqBand, target: Dp.EqBand) {
        check(actual.isEnabled && abs(actual.gain - target.gain) < 0.05f) { "band gain" }
        check(abs(actual.cutoffFrequency - target.cutoffFrequency) < 1f) { "band edge" }
    }

    private fun release(effect: Dp) {
        try { if (effect.hasControl()) effect.setEnabled(false) } catch (_: Exception) {}
        try { effect.release() } catch (_: Exception) {}
    }
}
