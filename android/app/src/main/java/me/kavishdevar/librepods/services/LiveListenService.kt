package me.kavishdevar.librepods.services

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.AudioRecordingConfiguration
import android.media.AudioRouting
import android.media.AudioTrack
import android.media.MediaRecorder
import android.os.Process
import android.os.SystemClock
import me.kavishdevar.librepods.audio.AudioRelay
import me.kavishdevar.librepods.audio.AudioRelayException
import me.kavishdevar.librepods.audio.LiveListenController
import me.kavishdevar.librepods.audio.LiveListenError
import me.kavishdevar.librepods.audio.LiveListenSessions
import me.kavishdevar.librepods.audio.microphoneOwnership
import me.kavishdevar.librepods.audio.isRoutedOnlyTo
import me.kavishdevar.librepods.audio.pcm16Format
import me.kavishdevar.librepods.audio.speechAttributes
import me.kavishdevar.librepods.audio.startOn

/** User-started microphone relay; never starts from boot or a Bluetooth broadcast. */
class LiveListenService : LiveAudioService(feature) {
    private val sessions get() = LiveListenController.sessions
    private var lease: LiveListenSessions.Lease? = null
    private var worker: Thread? = null
    @Volatile override var routedOutputId: Int? = null
        private set

    override fun routeLost() = stopWithError(LiveListenError.ROUTE_CHANGED)

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // A queued foreground start still needs acknowledgment after cancellation.
        val id = intent.audioSessionId()
        if (!acknowledge(startId, id, sessions::find, sessions::finish) { it.stop(LiveListenError.PERMISSION) }) return START_NOT_STICKY
        if (intent?.action == feature.stopAction) {
            // Ignore a delayed action from an earlier notification/session.
            if (id == lease?.id) {
                sessions.stop()
                worker?.interrupt()
                stopSelf()
            }
            if (lease == null) stopSelf(startId)
            return START_NOT_STICKY
        }
        val session = sessions.find(id)
        if (intent?.action != feature.startAction || session == null || !session.active) {
            session?.let { if (microphoneOwnership.cancelPending(it)) sessions.finish(it) }
            if (lease == null && worker == null) stopSelf(startId)
            return START_NOT_STICKY
        }
        if (worker != null) return START_NOT_STICKY
        if (!microphoneOwnership.claim(session)) { stopSelf(startId); return START_NOT_STICKY }
        lease = session
        try {
            if (!hasCapturePermissions(bluetooth = true)) throw AudioRelayException(LiveListenError.PERMISSION)
            showForeground(session.id, ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
            val granted = requestSpeechFocus(mainHandler) {
                if (lease === session) stopWithError(LiveListenError.FOCUS_LOST)
            }
            if (!granted) throw AudioRelayException(LiveListenError.FOCUS_LOST)
            worker = Thread({ runRelay(session, startId) }, "LibrePods-LiveListen").apply {
                isDaemon = true
                start()
            }
        } catch (e: Exception) {
            session.stop(relayError(e))
            finishOnMain(session, startId)
        }
        return START_NOT_STICKY
    }

    private fun relayError(error: Exception): LiveListenError = when (error) {
        is SecurityException -> LiveListenError.PERMISSION
        is AudioRelayException -> error.reason
        else -> LiveListenError.INITIALIZATION
    }

    @SuppressLint("MissingPermission")
    private fun runRelay(session: LiveListenSessions.Lease, startId: Int) {
        var recorder: AudioRecord? = null
        var player: AudioTrack? = null
        var routing: AudioRouting.OnRoutingChangedListener? = null
        var recordingCallback: AudioManager.AudioRecordingCallback? = null
        try {
            Process.setThreadPriority(Process.THREAD_PRIORITY_AUDIO)
            if (!session.active) return
            val address = getSharedPreferences("settings", MODE_PRIVATE).getString("mac_address", "") ?: ""
            val output = audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS).firstOrNull {
                address.isNotBlank() && it.address.equals(address, ignoreCase = true) &&
                    (it.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP || it.type == AudioDeviceInfo.TYPE_BLE_HEADSET)
            } ?: throw AudioRelayException(LiveListenError.NO_HEADPHONES)
            routedOutputId = output.id
            val microphone = audioManager.getDevices(AudioManager.GET_DEVICES_INPUTS).firstOrNull {
                it.type == AudioDeviceInfo.TYPE_BUILTIN_MIC
            } ?: throw AudioRelayException(LiveListenError.NO_MICROPHONE)
            val recordMinimum = AudioRecord.getMinBufferSize(SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
            val playMinimum = AudioTrack.getMinBufferSize(SAMPLE_RATE, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT)
            if (recordMinimum <= 0 || playMinimum <= 0) throw AudioRelayException(LiveListenError.INITIALIZATION)
            val input = AudioRecord.Builder().setAudioSource(MediaRecorder.AudioSource.VOICE_RECOGNITION)
                .setAudioFormat(pcm16Format(SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO))
                .setBufferSizeInBytes(maxOf(recordMinimum, CHUNK_SAMPLES * 4)).build()
            recorder = input
            val recordingMonitor = object : AudioManager.AudioRecordingCallback() {
                override fun onRecordingConfigChanged(configs: MutableList<AudioRecordingConfiguration>?) {
                    if (lease === session && session.active && configs?.any {
                        it.clientAudioSessionId == input.audioSessionId && it.isClientSilenced
                    } == true) stopWithError(LiveListenError.NO_MICROPHONE)
                }
            }
            input.registerAudioRecordingCallback(mainExecutor, recordingMonitor)
            recordingCallback = recordingMonitor
            val track = AudioTrack.Builder().setAudioAttributes(speechAttributes)
                .setAudioFormat(pcm16Format(SAMPLE_RATE, AudioFormat.CHANNEL_OUT_MONO))
                .setTransferMode(AudioTrack.MODE_STREAM).setPerformanceMode(AudioTrack.PERFORMANCE_MODE_LOW_LATENCY)
                .setBufferSizeInBytes(maxOf(playMinimum, CHUNK_SAMPLES * 4)).build()
            player = track
            if (input.state != AudioRecord.STATE_INITIALIZED || track.state != AudioTrack.STATE_INITIALIZED ||
                !input.setPreferredDevice(microphone) || !track.setPreferredDevice(output)) {
                throw AudioRelayException(LiveListenError.INITIALIZATION)
            }
            val silence = ShortArray(CHUNK_SAMPLES)
            track.startOn(output, CHUNK_SAMPLES, silence, { session.active },
                routeError = { AudioRelayException(LiveListenError.NO_HEADPHONES) },
                writeError = { AudioRelayException(LiveListenError.WRITE_FAILED) })
            if (!session.active) return
            input.startRecording()
            val inputDeadline = SystemClock.elapsedRealtime() + 1500
            while (session.active && input.routedDevice?.id != microphone.id) {
                if (!track.isRoutedOnlyTo(output)) throw AudioRelayException(LiveListenError.ROUTE_CHANGED)
                if (SystemClock.elapsedRealtime() >= inputDeadline) throw AudioRelayException(LiveListenError.NO_MICROPHONE)
                if (input.read(silence, 0, silence.size, AudioRecord.READ_NON_BLOCKING) < 0) {
                    throw AudioRelayException(LiveListenError.READ_FAILED)
                }
                Thread.sleep(4)
            }
            if (!session.active) return
            if (input.activeRecordingConfiguration?.isClientSilenced == true) throw AudioRelayException(LiveListenError.NO_MICROPHONE)
            val listener = AudioRouting.OnRoutingChangedListener {
                if (lease === session && session.active && (!track.isRoutedOnlyTo(output) || input.routedDevice?.id != microphone.id)) {
                    stopWithError(LiveListenError.ROUTE_CHANGED)
                }
            }
            routing = listener
            track.addOnRoutingChangedListener(listener, mainHandler)
            input.addOnRoutingChangedListener(listener, mainHandler)
            sessions.listening(session)
            AudioRelay(
                read = { input.read(it, 0, it.size, AudioRecord.READ_NON_BLOCKING) },
                write = { data, offset, count -> track.write(data, offset, count, AudioTrack.WRITE_NON_BLOCKING) },
                active = { session.active },
                routeSafe = { track.isRoutedOnlyTo(output) && input.routedDevice?.id == microphone.id },
                gain = { LiveListenController.gain }, idle = { Thread.sleep(4) },
                nowMillis = { SystemClock.elapsedRealtime() }, chunkSamples = CHUNK_SAMPLES
            ).run()
        } catch (_: InterruptedException) {
            // Explicit stop, noisy route, focus loss, and onDestroy interrupt this worker.
        } catch (e: Exception) {
            session.stop(relayError(e))
        } finally {
            recordingCallback?.let { callback -> runCatching { recorder?.unregisterAudioRecordingCallback(callback) } }
            routing?.let { listener ->
                runCatching { recorder?.removeOnRoutingChangedListener(listener) }
                runCatching { player?.removeOnRoutingChangedListener(listener) }
            }
            runCatching { recorder?.stop() }
            runCatching { player?.pause(); player?.flush() }
            runCatching { recorder?.release() }
            runCatching { player?.release() }
            // Release the global lease only after both native audio resources are gone.
            mainHandler.post { finishOnMain(session, startId) }
        }
    }

    private fun finishOnMain(session: LiveListenSessions.Lease, startId: Int) {
        if (lease === session) {
            releaseSpeechFocus(ignoreFailure = true)
            lease = null
            routedOutputId = null
            worker = null
            removeForeground()
        }
        microphoneOwnership.release(session)
        sessions.finish(session)
        stopSelf(startId)
    }

    private fun stopWithError(reason: LiveListenError) {
        val session = lease ?: return
        sessions.stop(session, reason)
        worker?.interrupt()
        stopSelf()
    }

    override fun onTimeout(startId: Int) {
        if (!bootstrapOnly) return
        lease?.stop(LiveListenError.INITIALIZATION)
        worker?.interrupt()
        stopSelf(startId)
    }

    override fun onDestroy() {
        lease?.stop()
        worker?.interrupt()
        unregisterRouteCallbacks()
        releaseSpeechFocus()
        if (worker == null) lease?.let { microphoneOwnership.release(it); sessions.finish(it) }
        removeForeground()
        super.onDestroy()
    }

    companion object {
        private val feature = LiveAudioFeature.LISTEN
        private const val SAMPLE_RATE = 48000
        private const val CHUNK_SAMPLES = 480

        fun start(context: Context) = context.onAudioServiceMain {
            val sessions = LiveListenController.sessions
            val session = sessions.begin() ?: return@onAudioServiceMain
            feature.start(context, session, session.id, bluetooth = true, reject = {
                session.stop(if (it == CaptureStartError.BUSY) LiveListenError.MICROPHONE_BUSY else LiveListenError.PERMISSION)
            }, finish = { sessions.finish(session) })
        }

        fun stop(context: Context) = context.onAudioServiceMain {
            val sessions = LiveListenController.sessions
            val session = sessions.stop() ?: return@onAudioServiceMain
            feature.stop(context, session) { sessions.finish(session) }
        }
    }
}
