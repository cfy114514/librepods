/*
    LibrePods - AirPods liberated from Apple’s ecosystem
    Copyright (C) 2025 LibrePods contributors

    This program is free software: you can redistribute it and/or modify
    it under the terms of the GNU General Public License as published by
    the Free Software Foundation, either version 3 of the License, or
    any later version.

    This program is distributed in the hope that it will be useful,
    but WITHOUT ANY WARRANTY; without even the implied warranty of
    MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
    GNU General Public License for more details.

    You should have received a copy of the GNU General Public License
    along with this program.  If not, see <https://www.gnu.org/licenses/>.
*/

package me.kavishdevar.librepods.core.utils

import android.content.Context
import android.media.AudioAttributes
import android.media.SoundPool
import android.os.SystemClock
import android.util.Log
import me.kavishdevar.librepods.core.R

/** Shared by call and preview detection. No native pool, sample decoding or
 * playback until the first detector actually starts. */
internal object GestureFeedback {
    @Volatile private var cues: GestureCues? = null

    @Synchronized fun prepare(context: Context) {
        if (cues != null) return
        var opened: SoundPool? = null
        try {
            val pool = SoundPool.Builder()
                .setMaxStreams(3)
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ASSISTANCE_ACCESSIBILITY)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build()
                )
                .build()
            opened = pool
            val player = GestureCues(
                play = { id, left, right -> pool.play(id, left, right, 1, 0, 1f) },
                stop = pool::stop
            )
            // Load callbacks can arrive in any order. Each sample becomes usable independently.
            pool.setOnLoadCompleteListener { _, id, status -> player.loaded(id, status) }
            player.tick = pool.load(context, R.raw.blip_no, 1)
            player.yes = pool.load(context, R.raw.confirm_yes, 1)
            player.no = pool.load(context, R.raw.confirm_no, 1)
            cues = player
        } catch (e: RuntimeException) {
            opened?.release()
            Log.w("GestureFeedback", "Could not load optional gesture cues", e)
        }
    }

    fun playDirectional(vertical: Boolean, speed: Double) {
        cues?.direction(vertical, speed > 0, SystemClock.uptimeMillis())
    }

    fun playConfirmation(answer: Boolean) {
        cues?.confirmation(answer)
    }
}
