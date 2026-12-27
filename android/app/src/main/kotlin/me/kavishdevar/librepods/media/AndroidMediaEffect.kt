// SPDX-License-Identifier: GPL-3.0-or-later
// Adapted from Howenxiang's librepods-org/librepods#1042 (f28ec991).
package me.kavishdevar.librepods.media

import android.media.audiofx.AudioEffect
import android.media.audiofx.DynamicsProcessing as Dp
import kotlin.math.abs

/** Independent stereo curves with neutral center and LFE on the spatial mixer. */
internal class AndroidMediaEffect(id: Int, curve: MediaCurve) : MediaEffect {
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
        check(MixerLayout.supported(channels)) { "layout " + channels }
        val layouts = listOf(equalizer(curve, 0), equalizer(curve, 1), equalizer(curve, null))
        for (channel in 0 until channels) {
            val layout = MixerLayout.side(channels, channel) ?: 2
            val target = layouts[layout]
            effect.setPreEqByChannelIndex(channel, target)
            val returned = effect.getPreEqByChannelIndex(channel)
            check(returned.isEnabled && returned.bandCount == 8) { "band count" }
            for (i in 0..7) {
                val actual = returned.getBand(i)
                check(actual.isEnabled && abs(actual.gain - target.getBand(i).gain) < 0.05f) { "band gain" }
                check(abs(actual.cutoffFrequency - MediaCurve.edges[i]) < 1f) { "band edge" }
            }
        }
    }

    private fun release(effect: Dp) {
        try { if (effect.hasControl()) effect.setEnabled(false) } catch (_: Exception) {}
        try { effect.release() } catch (_: Exception) {}
    }
}
