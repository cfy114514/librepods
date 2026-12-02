package me.kavishdevar.librepods.services

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.IntentFilter
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Handler
import android.os.IBinder
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Looper
import android.util.Log
import androidx.core.app.NotificationCompat
import me.kavishdevar.librepods.MainActivity
import me.kavishdevar.librepods.R
import me.kavishdevar.librepods.audio.CaptureLease
import me.kavishdevar.librepods.audio.microphoneOwnership
import me.kavishdevar.librepods.audio.speechAttributes

private fun Context.onAudioServiceMain(action: () -> Unit) {
    if (Looper.myLooper() == Looper.getMainLooper()) action() else mainExecutor.execute(action)
}

internal fun Context.hasCapturePermissions(bluetooth: Boolean) =
    checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED &&
        (!bluetooth || checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED)

internal enum class CaptureStartError { BUSY, PERMISSION, SERVICE }

internal enum class LiveAudioFeature(
    val service: Class<out Service>, val channel: String, action: String, val notificationId: Int,
    val stopRequest: Int, val title: Int, val starting: Int, val active: Int
) {
    LISTEN(LiveListenService::class.java, "live_listen", "LIVE_LISTEN", 40, 1,
        R.string.live_listen, R.string.live_listen_starting, R.string.live_listen_notification),
    TRANSLATION(LiveTranslationService::class.java, "live_translation", "LIVE_TRANSLATION", 41, 2,
        R.string.live_translation, R.string.translation_starting, R.string.translation_listening);

    val startAction = "me.kavishdevar.librepods.${action}_START"
    val stopAction = "me.kavishdevar.librepods.${action}_STOP"

    fun <T : CaptureLease> start(context: Context, begin: () -> T?, bluetooth: Boolean,
        reject: (T, CaptureStartError) -> Unit, finish: (T) -> Unit) = context.onAudioServiceMain {
        val session = begin() ?: return@onAudioServiceMain
        val error = when {
            !microphoneOwnership.acquire(session) -> CaptureStartError.BUSY
            !context.hasCapturePermissions(bluetooth) -> CaptureStartError.PERMISSION
            else -> try {
                context.startForegroundService(intent(context, startAction, session.id))
                return@onAudioServiceMain
            } catch (_: Exception) { CaptureStartError.SERVICE }
        }
        reject(session, error)
        if (error != CaptureStartError.BUSY) microphoneOwnership.release(session)
        finish(session)
    }

    fun <T : Any> stop(context: Context, stopSession: () -> T?, finish: (T) -> Unit) = context.onAudioServiceMain {
        val session = stopSession() ?: return@onAudioServiceMain
        if (microphoneOwnership.cancelPending(session)) finish(session)
        else context.stopService(Intent(context, service))
    }

    fun intent(context: Context, action: String, id: Long): Intent =
        Intent(context, service).setAction(action).putExtra("session", id)
}

abstract class LiveAudioService internal constructor(private val feature: LiveAudioFeature) : Service() {
    protected val mainHandler = Handler(Looper.getMainLooper())
    protected lateinit var audioManager: AudioManager
    protected abstract val routedOutputId: Int?
    protected abstract fun routeLost()
    protected open fun becomingNoisy() = routeLost()
    private var callbacksRegistered = false
    private val noisy = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) = becomingNoisy()
    }
    private val devices = object : AudioDeviceCallback() {
        override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>) {
            if (removedDevices.any { it.id == routedOutputId }) routeLost()
        }
    }

    override fun onCreate() {
        super.onCreate()
        audioManager = getSystemService(AudioManager::class.java)
        registerReceiver(noisy, IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY), RECEIVER_NOT_EXPORTED)
        audioManager.registerAudioDeviceCallback(devices, mainHandler)
        callbacksRegistered = true
    }

    override fun onBind(intent: Intent?): IBinder? = null

    protected fun unregisterRouteCallbacks(ignoreReceiverFailure: Boolean = false) {
        if (ignoreReceiverFailure) runCatching { unregisterReceiver(noisy) }
        else if (callbacksRegistered) unregisterReceiver(noisy) else return
        audioManager.unregisterAudioDeviceCallback(devices)
        callbacksRegistered = false
    }

    private var speechFocus: AudioFocusRequest? = null

    protected fun requestSpeechFocus(handler: Handler? = null, onLoss: () -> Unit): Boolean {
        val listener = AudioManager.OnAudioFocusChangeListener { if (it != AudioManager.AUDIOFOCUS_GAIN) onLoss() }
        val request = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
            .setAudioAttributes(speechAttributes).setWillPauseWhenDucked(true).setAcceptsDelayedFocusGain(false)
            .apply {
                if (handler == null) setOnAudioFocusChangeListener(listener)
                else setOnAudioFocusChangeListener(listener, handler)
            }.build()
        speechFocus = request
        return audioManager.requestAudioFocus(request) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
    }

    protected fun releaseSpeechFocus(ignoreFailure: Boolean = false) {
        val request = speechFocus ?: return
        if (ignoreFailure) runCatching { audioManager.abandonAudioFocusRequest(request) }
        else audioManager.abandonAudioFocusRequest(request)
        speechFocus = null
    }

    private enum class State { STOPPED, STARTING, ACTIVE }
    private var state = State.STOPPED

    final override fun onTimeout(startId: Int) {
        if (state != State.STARTING) return
        onBootstrapTimeout()
        stopSelf(startId)
    }

    protected abstract fun onBootstrapTimeout()

    /** Even a cancelled pending start must acknowledge Android's foreground-service deadline. */
    internal fun <T : CaptureLease> claimCommand(
        intent: Intent?, startId: Int, find: (Long) -> T?, finish: (T) -> Unit,
        permissionFailure: (T) -> Unit, currentLease: () -> T?, stop: () -> Unit
    ): T? {
        val id = intent?.getLongExtra("session", -1) ?: -1L
        if (state == State.STOPPED) {
            try {
                showForeground(id, null)
            } catch (error: Exception) {
                val session = find(id)
                if (session != null && microphoneOwnership.cancelPending(session)) {
                    permissionFailure(session)
                    finish(session)
                }
                Log.w(feature.service.simpleName, "Could not acknowledge foreground start", error)
                stopSelf(startId)
                return null
            }
        }
        if (intent?.action == feature.stopAction) {
            if (id == currentLease()?.id) stop()
            // Stop can clear the lease synchronously.
            if (currentLease() == null) stopSelf(startId)
            return null
        }
        if (currentLease() != null) return null
        val session = find(id)
        if (intent?.action != feature.startAction || session == null || !session.active) {
            if (session != null && microphoneOwnership.cancelPending(session)) finish(session)
        } else if (microphoneOwnership.claim(session)) {
            return session
        }
        stopSelf(startId)
        return null
    }

    @OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
    protected fun showForeground(id: Long, activeType: Int?) {
        val title = getString(feature.title)
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(feature.channel, title, NotificationManager.IMPORTANCE_LOW))
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        val stop = PendingIntent.getService(this, feature.stopRequest, feature.intent(this, feature.stopAction, id), flags)
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), flags)
        val notification = NotificationCompat.Builder(this, feature.channel)
            .setSmallIcon(R.drawable.airpods).setContentTitle(title)
            .setContentText(getString(if (activeType == null) feature.starting else feature.active))
            .setContentIntent(open).setOngoing(true).setOnlyAlertOnce(true)
            .addAction(0, getString(R.string.live_listen_stop), stop).build()
        val type = activeType ?: if (Build.VERSION.SDK_INT >= 34) ServiceInfo.FOREGROUND_SERVICE_TYPE_SHORT_SERVICE else 0
        startForeground(feature.notificationId, notification, type)
        state = if (activeType == null) State.STARTING else State.ACTIVE
    }

    protected fun removeForeground() {
        stopForeground(Service.STOP_FOREGROUND_REMOVE)
        state = State.STOPPED
    }
}
