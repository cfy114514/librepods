// SPDX-License-Identifier: GPL-3.0-or-later
// Adapted from Howenxiang's librepods-org/librepods#1042 (f28ec991).
package me.kavishdevar.librepods.media

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.media.AudioPlaybackConfiguration
import android.media.audiofx.AudioEffect
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import me.kavishdevar.librepods.utils.AudioOwner
import me.kavishdevar.librepods.utils.musicAttributes

/** No thread or listeners until an explicit opt-in. Platform calls, effect
 * creation and teardown are serialized, even across a quick change of pair. */
internal class MediaAssist(
    private val context: Context,
    private val current: (AudioOwner) -> Boolean,
    private val interrupted: (AudioOwner) -> Boolean,
    private val create: (Int, MediaCurve) -> MediaEffect = ::AndroidMediaEffect,
    private val testHandler: Handler? = null
) : MediaProcessor {
    private val thread = HandlerThread("LibrePods media EQ")
    private val worker = lazy { testHandler ?: Handler(thread.apply { start() }.looper) }
    private val handler by worker
    private val audio by lazy { requireNotNull(context.getSystemService(AudioManager::class.java)) }
    private val music by lazy { musicAttributes() }
    private var closed = false
    @Volatile private var active: Session? = null

    override fun start(owner: AudioOwner, curve: MediaCurve, report: (MediaStatus) -> Unit) {
        if (closed) return
        stop()
        val session = Session(owner, curve, report)
        active = session
        handler.post { session.start() }
    }

    override fun edit(curve: MediaCurve) {
        val session = active ?: return
        session.curve = curve
        // A drag can produce a value every frame. Keep the last one and
        // update during the drag without queuing a task for each position.
        if (!handler.hasCallbacks(session.change)) handler.postDelayed(session.change, 45)
    }

    override fun checkPlayback() {
        val session = active ?: return
        handler.post { session.evaluate() }
    }

    override fun stop() {
        val old = active ?: return
        active = null
        handler.post { old.release() }
    }

    override fun close() {
        if (closed) return
        closed = true
        stop()
        if (worker.isInitialized() && testHandler == null) handler.post { thread.quitSafely() }
    }

    private inner class Session(
        private val owner: AudioOwner,
        @Volatile var curve: MediaCurve,
        private val report: (MediaStatus) -> Unit
    ) {
        private val sessions = MediaSessions(context.packageName)
        private val removedPorts = mutableSetOf<Int>()
        private val engine = MediaEngine(create)
        private val cleanup = ArrayDeque<() -> Unit>()
        private var stopped = false
        private var last: MediaStatus? = null
        val change = Runnable { evaluate() }
        private val verify = Runnable { evaluate() }
        private val settle = Runnable { evaluate(allowSettle = false) }

        private val mode = AudioManager.OnModeChangedListener { evaluate() }
        private val playback = object : AudioManager.AudioPlaybackCallback() {
            override fun onPlaybackConfigChanged(configs: MutableList<AudioPlaybackConfiguration>?) = evaluate()
        }
        private val outputs = object : AudioDeviceCallback() {
            override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>) {
                for (port in addedDevices) if (port.isSink) removedPorts.remove(port.id)
                evaluate()
            }
            override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>) {
                // The music route may lag a removal even without BECOMING_NOISY.
                // A different output disappearing must leave this effect alone.
                for (port in removedDevices) {
                    if (port.isSink && (port.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP ||
                            port.type == AudioDeviceInfo.TYPE_BLE_HEADSET)) removedPorts += port.id
                }
                evaluate()
            }
        }
        private val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                if (stopped || active !== this@Session) return
                if (intent.action == AudioManager.ACTION_AUDIO_BECOMING_NOISY) {
                    // The route can still report the disappearing headphones.
                    // Do not resume from an old announcement on the next check.
                    handler.removeCallbacks(verify)
                    handler.removeCallbacks(settle)
                    handler.removeCallbacks(change)
                    sessions.clear()
                    engine.stop()
                    publish(MediaStatus.WRONG_ROUTE)
                    return
                }
                val sender = if (Build.VERSION.SDK_INT >= 34) {
                    try { sentFromPackage } catch (_: Exception) { return }
                } else null
                if (sessions.event(intent, sender)) evaluate()
            }
        }

        fun start() {
            if (active !== this || !current(owner)) return
            try {
                audio.registerAudioPlaybackCallback(playback, handler)
                cleanup.addFirst { audio.unregisterAudioPlaybackCallback(playback) }
                audio.registerAudioDeviceCallback(outputs, handler)
                cleanup.addFirst { audio.unregisterAudioDeviceCallback(outputs) }
                audio.addOnModeChangedListener({ handler.post(it) }, mode)
                cleanup.addFirst { audio.removeOnModeChangedListener(mode) }
                val filter = IntentFilter(AudioEffect.ACTION_OPEN_AUDIO_EFFECT_CONTROL_SESSION).apply {
                    addAction(AudioEffect.ACTION_CLOSE_AUDIO_EFFECT_CONTROL_SESSION)
                    addAction(AudioManager.ACTION_AUDIO_BECOMING_NOISY)
                }
                // Music and movie players run outside LibrePods. Treat their
                // announcements as hints and independently verify Android's route.
                context.registerReceiver(receiver, filter, null, handler, Context.RECEIVER_EXPORTED)
                cleanup.addFirst { context.unregisterReceiver(receiver) }
            } catch (_: Exception) {
                release()
                publish(MediaStatus.UNAVAILABLE)
                return
            }
            evaluate()
        }

        private fun publish(status: MediaStatus) {
            if (last != status && active === this) {
                last = status
                report(status)
            }
        }

        fun evaluate(allowSettle: Boolean = true) {
            if (stopped) return
            handler.removeCallbacks(verify)
            handler.removeCallbacks(settle)
            handler.removeCallbacks(change)
            if (active !== this || !current(owner)) return release()
            if (curve.neutral) {
                engine.stop()
                publish(MediaStatus.FLAT)
                return
            }
            try {
                val playback = context.readPlayer(audio, music, owner.address.value, removedPorts) { interrupted(owner) }
                if (active !== this || !current(owner)) return release()
                val status = engine.evaluate(playback, sessions.player, curve)
                if (active !== this || !current(owner)) return release()
                if (status == MediaStatus.ACTIVE && interrupted(owner)) {
                    engine.stop()
                    publish(MediaStatus.SUSPENDED)
                    return
                }
                publish(status)
                // Route changes between outputs that are already attached may not
                // trigger a device callback. No polling when disabled or paused.
                if (status == MediaStatus.ACTIVE) handler.postDelayed(verify, 1_000L)
                // A valid media configuration sometimes arrives before
                // isMusicActive. Recheck once. An empty pause costs nothing.
                else if (allowSettle && playback.starting && sessions.player != null)
                    handler.postDelayed(settle, 250L)
                else if (status == MediaStatus.WRONG_ROUTE && sessions.player != null && audio.isMusicActive)
                    handler.postDelayed(verify, 2_500L)
            } catch (_: Exception) {
                engine.stop()
                publish(MediaStatus.UNAVAILABLE)
            }
        }

        fun release() {
            if (stopped) return
            stopped = true
            handler.removeCallbacks(verify)
            handler.removeCallbacks(settle)
            handler.removeCallbacks(change)
            engine.stop()
            sessions.clear()
            while (cleanup.isNotEmpty()) runCatching { cleanup.removeFirst().invoke() }
        }
    }
}
