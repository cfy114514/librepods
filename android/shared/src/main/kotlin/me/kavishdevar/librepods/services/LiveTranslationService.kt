package me.kavishdevar.librepods.services

import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioDeviceInfo
import android.os.Bundle
import android.os.ParcelFileDescriptor
import android.system.Os
import android.system.OsConstants
import android.speech.RecognitionListener
import android.speech.RecognitionSupport
import android.speech.RecognitionSupportCallback
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.view.translation.TranslationCapability
import android.view.translation.Translator
import kotlinx.coroutines.CancellableContinuation
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import me.kavishdevar.librepods.audio.TranslationAudioPlayback
import me.kavishdevar.librepods.audio.microphoneOwnership
import me.kavishdevar.librepods.translation.LiveTranslationController
import me.kavishdevar.librepods.translation.PlatformTranslationCapabilities
import me.kavishdevar.librepods.translation.PlatformTranslationClient
import me.kavishdevar.librepods.translation.RecognitionFailureKind
import me.kavishdevar.librepods.translation.RecognitionTurns
import me.kavishdevar.librepods.translation.TranslationError
import me.kavishdevar.librepods.translation.TranslationException
import me.kavishdevar.librepods.translation.TranslationLine
import me.kavishdevar.librepods.translation.TranslationOutput
import me.kavishdevar.librepods.translation.TranslationPair
import me.kavishdevar.librepods.translation.TranslationSentenceQueue
import me.kavishdevar.librepods.translation.TranslationSessions
import me.kavishdevar.librepods.translation.pair
import me.kavishdevar.librepods.translation.planRecognitionFailure
import java.io.File
import java.util.Locale
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** Explicit UI start only. Uses installed system on-device engines; never falls back to cloud ASR. */
class LiveTranslationService : LiveAudioService(feature) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var lease: TranslationSessions.Lease? = null
    private var recognizer: SpeechRecognizer? = null
    private var translator: Translator? = null
    private var tts: TextToSpeech? = null
    private var initialization: Job? = null
    private var processing: Job? = null
    private var retry: Job? = null
    private var recognitionWatchdog: Job? = null
    private var synthesis: Pair<String, CancellableContinuation<Unit>>? = null
    private var nextSynthesis = 0L
    private val recognitionTurns = RecognitionTurns()
    @Volatile private var playbackDevice: AudioDeviceInfo? = null
    private var recognitionFailures = 0
    private var cleanupStarted = false
    private var destroyed = false
    private val sentences = TranslationSentenceQueue()
    private var speechIntent: Intent? = null
    override val routedOutputId get() = playbackDevice?.id

    override fun routeLost() = requestStop(TranslationError.ROUTE_CHANGED)
    override fun becomingNoisy() {
        if (lease?.output == TranslationOutput.AIRPODS) routeLost()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val session = claimCommand(intent, startId, sessions::find, sessions::finish,
            permissionFailure = { sessions.stop(it, TranslationError.PERMISSION) },
            currentLease = { lease }, stop = { requestStop() }) ?: return START_NOT_STICKY
        lease = session
        initialization = launchTranslation({ if (it is SecurityException) TranslationError.PERMISSION else TranslationError.SERVICE }) {
            if (!hasCapturePermissions(session.output == TranslationOutput.AIRPODS))
                throw TranslationException(TranslationError.PERMISSION)
            val type = ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE or
                (if (session.output == TranslationOutput.CAPTIONS) 0 else ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
            showForeground(session.id, type)
            if (!SpeechRecognizer.isOnDeviceRecognitionAvailable(this))
                throw TranslationException(TranslationError.NO_RECOGNIZER)
            val capability = withTimeout(10_000) {
                PlatformTranslationCapabilities.load(this@LiveTranslationService).firstOrNull {
                    it.state == TranslationCapability.STATE_ON_DEVICE && it.pair() == session.pair
                }
            } ?: throw TranslationException(TranslationError.NO_TRANSLATOR)
            translator = withTimeout(10_000) { PlatformTranslationClient(this@LiveTranslationService).create(capability) }
            recognizer = SpeechRecognizer.createOnDeviceSpeechRecognizer(this)
            speechIntent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE, session.pair.source)
                .putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
                .putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                .putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
            withTimeout(10_000) { checkSpeechLanguage(session.pair.source) }
            if (session.output != TranslationOutput.CAPTIONS) {
                playbackDevice = TranslationAudioPlayback(this).selectDevice(session.output, session.address)
                withTimeout(10_000) { initializeVoice(session.pair.target) }
                val granted = requestSpeechFocus {
                    if (lease === session) requestStop(TranslationError.AUDIO)
                }
                if (!granted) throw TranslationException(TranslationError.AUDIO)
            }
            sessions.listening(session)
            listen(session)
        }
        return START_NOT_STICKY
    }

    private suspend fun checkSpeechLanguage(tag: String) = suspendCancellableCoroutine<Unit> { continuation ->
        recognizer!!.checkRecognitionSupport(speechIntent!!, mainExecutor, object : RecognitionSupportCallback {
            override fun onSupportResult(support: RecognitionSupport) {
                if (!continuation.isActive) return
                val installed = support.installedOnDeviceLanguages
                val language = Locale.forLanguageTag(tag).language
                val available = installed.find { it.equals(tag, true) } ?: installed.find { Locale.forLanguageTag(it).language == language }
                if (available == null) continuation.resumeWithException(TranslationException(TranslationError.LANGUAGE_MODEL))
                else { speechIntent!!.putExtra(RecognizerIntent.EXTRA_LANGUAGE, available); continuation.resume(Unit) }
            }
            override fun onError(error: Int) {
                if (!continuation.isActive) return
                // Some offline providers cannot check support; the offline recognizer still
                // validates the language when listening starts. There is no network fallback.
                if (error == SpeechRecognizer.ERROR_CANNOT_CHECK_SUPPORT) continuation.resume(Unit)
                else continuation.resumeWithException(TranslationException(TranslationError.LANGUAGE_MODEL))
            }
        })
    }

    private suspend fun initializeVoice(tag: String) {
        val ready = suspendCancellableCoroutine<Boolean> { continuation ->
            tts = TextToSpeech(this) { status -> if (continuation.isActive) continuation.resume(status == TextToSpeech.SUCCESS) }
        }
        val engine = tts ?: throw TranslationException(TranslationError.NO_VOICE)
        val locale = Locale.forLanguageTag(tag)
        val voice = engine.voices?.filter { !it.isNetworkConnectionRequired && TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED !in it.features && it.locale.language == locale.language }
            ?.sortedByDescending { it.locale == locale }?.firstOrNull()
        if (!ready || voice == null || engine.setVoice(voice) != TextToSpeech.SUCCESS)
            throw TranslationException(TranslationError.NO_VOICE)
        engine.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) {}
            override fun onDone(utteranceId: String?) = completeSynthesis(utteranceId, true)
            override fun onStop(utteranceId: String?, interrupted: Boolean) = completeSynthesis(utteranceId, false)
            @Deprecated("Compatibility callback")
            override fun onError(utteranceId: String?) = completeSynthesis(utteranceId, false)
            override fun onError(utteranceId: String?, errorCode: Int) = completeSynthesis(utteranceId, false)
        })
    }

    private fun completeSynthesis(id: String?, succeeded: Boolean) {
        mainExecutor.execute {
            val pending = synthesis?.takeIf { it.first == id } ?: return@execute
            synthesis = null
            if (pending.second.isActive) {
                if (succeeded) pending.second.resume(Unit)
                else pending.second.resumeWithException(TranslationException(TranslationError.NO_VOICE))
            }
        }
    }

    private fun installRecognitionListener(session: TranslationSessions.Lease, turn: Long) {
        recognizer!!.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) {}
            override fun onBeginningOfSpeech() {}
            override fun onRmsChanged(rmsdB: Float) {}
            override fun onBufferReceived(buffer: ByteArray?) {}
            override fun onEndOfSpeech() {}
            override fun onEvent(eventType: Int, params: Bundle?) {}
            override fun onPartialResults(results: Bundle?) {
                if (!session.active || !recognitionTurns.accepts(turn)) return
                sessions.partial(session, results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty())
            }
            override fun onResults(results: Bundle?) {
                if (!session.active || !recognitionTurns.complete(turn)) return
                recognitionWatchdog?.cancel()
                recognitionFailures = 0
                val offered = sentences.offer(results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty())
                sessions.addLine(session, offered.accepted?.let { TranslationLine(it.id, it.text) }, offered.skipped)
                processSentences(session)
                scheduleListen(session, 500)
            }
            override fun onError(error: Int) {
                if (!session.active || !recognitionTurns.complete(turn)) return
                recognitionWatchdog?.cancel()
                val kind = when (error) {
                    SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> RecognitionFailureKind.SILENCE
                    SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> RecognitionFailureKind.BUSY
                    SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE, SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED -> RecognitionFailureKind.LANGUAGE_MODEL
                    SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> RecognitionFailureKind.PERMISSION
                    SpeechRecognizer.ERROR_AUDIO -> RecognitionFailureKind.AUDIO
                    else -> RecognitionFailureKind.SERVICE
                }
                sessions.partial(session, "")
                recognitionFailures = if (kind == RecognitionFailureKind.BUSY) recognitionFailures + 1 else 0
                val plan = planRecognitionFailure(kind, recognitionFailures)
                val retryMillis = plan.retryMillis
                if (retryMillis != null) scheduleListen(session, retryMillis)
                else requestStop(checkNotNull(plan.stopError))
            }
        })
    }

    private fun listen(session: TranslationSessions.Lease) {
        if (!session.active) return
        val turn = recognitionTurns.begin() ?: return
        try {
            installRecognitionListener(session, turn)
            recognizer!!.startListening(speechIntent!!)
            recognitionWatchdog?.cancel()
            recognitionWatchdog = launchTranslation({
                if (it is SecurityException) TranslationError.PERMISSION else TranslationError.SERVICE
            }) {
                delay(45_000)
                if (session.active && recognitionTurns.accepts(turn)) {
                    recognizer?.stopListening()
                    delay(3000)
                    if (session.active && recognitionTurns.accepts(turn)) requestStop(TranslationError.TIMEOUT)
                }
            }
        } catch (_: SecurityException) { requestStop(TranslationError.PERMISSION) }
        catch (_: Exception) { requestStop(TranslationError.SERVICE) }
    }
    private fun scheduleListen(session: TranslationSessions.Lease, millis: Long) {
        retry?.cancel()
        retry = scope.launch { delay(millis); listen(session) }
    }

    private fun processSentences(session: TranslationSessions.Lease) {
        if (processing?.isActive == true || !session.active) return
        processing = launchTranslation({ TranslationError.TRANSLATION }) {
            while (session.active) {
                val sentence = sentences.take() ?: break
                val result = withTimeout(10_000) { PlatformTranslationClient(this@LiveTranslationService).translate(translator!!, sentence.text) }
                sessions.translated(session, sentence.id, result)
                if (session.output != TranslationOutput.CAPTIONS) speak(session, result)
            }
        }
    }

    private fun launchTranslation(fallback: (Exception) -> TranslationError, work: suspend () -> Unit) = scope.launch {
        try {
            work()
        } catch (_: TimeoutCancellationException) {
            requestStop(TranslationError.TIMEOUT)
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            requestStop((error as? TranslationException)?.reason ?: fallback(error))
        }
    }

    private fun pauseRecognition() {
        recognitionTurns.pause()
        retry?.cancel()
        recognitionWatchdog?.cancel()
        runCatching { recognizer?.cancel() }
    }

    private suspend fun speak(session: TranslationSessions.Lease, text: String) {
        // Never transcribe our own spoken translation; late ASR callbacks lose their turn.
        pauseRecognition()
        sessions.partial(session, "")
        try { synthesizeAndPlay(session, text) }
        finally {
            recognitionTurns.resume()
            if (session.active) scheduleListen(session, 500)
        }
    }

    private suspend fun synthesizeAndPlay(session: TranslationSessions.Lease, text: String) = withContext(Dispatchers.IO) {
        val directory = File(cacheDir, "translation-audio").apply { mkdirs() }
        val file = File.createTempFile("phrase-${session.id}-", ".wav", directory)
        try {
            ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_WRITE or ParcelFileDescriptor.MODE_TRUNCATE).use { descriptor ->
                // TTS needs a seekable WAV destination. Unlink it while the descriptor is open:
                // stop/crash/process death cannot leave a recording in the application cache.
                if (!file.delete()) throw TranslationException(TranslationError.AUDIO)
                withContext(Dispatchers.Main.immediate) {
                    val utterance = "${session.id}-${++nextSynthesis}"
                    withTimeout(20_000) {
                        suspendCancellableCoroutine<Unit> { continuation ->
                            synthesis = utterance to continuation
                            continuation.invokeOnCancellation {
                                mainExecutor.execute {
                                    if (synthesis?.first == utterance) {
                                        synthesis = null
                                        runCatching { tts?.stop() }
                                    }
                                }
                            }
                            if (tts!!.synthesizeToFile(text, Bundle(), descriptor, utterance) != TextToSpeech.SUCCESS) {
                                synthesis = null
                                continuation.resumeWithException(TranslationException(TranslationError.NO_VOICE))
                            }
                        }
                    }
                }
                if (!session.active) return@withContext
                if (Os.fstat(descriptor.fileDescriptor).st_size !in 44..(8L * 1024 * 1024 + 65536))
                    throw TranslationException(TranslationError.AUDIO)
                val worker = coroutineContext[Job]!!
                Os.lseek(descriptor.fileDescriptor, 0, OsConstants.SEEK_SET)
                ParcelFileDescriptor.AutoCloseInputStream(ParcelFileDescriptor.dup(descriptor.fileDescriptor)).use { input ->
                    TranslationAudioPlayback(this@LiveTranslationService).play(input,
                        playbackDevice ?: throw TranslationException(TranslationError.AUDIO),
                        active = { session.active && worker.isActive })
                }
            }
        } finally { file.delete() }
    }

    private fun requestStop(error: TranslationError? = null) {
        val session = lease ?: return
        sessions.stop(session, error)
        if (cleanupStarted) return
        cleanupStarted = true
        pauseRecognition()
        runCatching { recognizer?.destroy() }
        recognizer = null
        runCatching { tts?.stop() }
        initialization?.cancel()
        processing?.cancel()
        scope.launch {
            initialization?.join()
            processing?.join() // AudioTrack's finally releases resources before another capture may start.
            translator?.let { runCatching { it.destroy() } }
            translator = null
            runCatching { tts?.shutdown() }
            tts = null
            synthesis = null
            releaseSpeechFocus()
            sentences.clear()
            removeForeground()
            lease = null
            initialization = null
            processing = null
            playbackDevice = null
            recognitionFailures = 0
            cleanupStarted = false
            recognitionTurns.resume()
            microphoneOwnership.release(session)
            if (!destroyed) stopSelf(latestCommandId)
            sessions.finish(session)
            // A new start may reach this same instance before Android destroys it.
            if (destroyed) scope.cancel()
        }
    }

    override fun onBootstrapTimeout() = requestStop(TranslationError.TIMEOUT)

    override fun onDestroy() {
        destroyed = true
        requestStop()
        if (lease == null) {
            scope.cancel()
            removeForeground()
        }
        unregisterRouteCallbacks()
        super.onDestroy()
    }

    companion object {
        private val feature = LiveAudioFeature.TRANSLATION
        private val sessions get() = LiveTranslationController.sessions

        internal fun start(context: Context, pair: TranslationPair, output: TranslationOutput, address: String?) =
            feature.start(context, { sessions.begin(pair, output, address) }, bluetooth = output == TranslationOutput.AIRPODS,
                reject = { session, error -> sessions.stop(session, when (error) {
                    CaptureStartError.BUSY -> TranslationError.MICROPHONE_BUSY
                    CaptureStartError.PERMISSION -> TranslationError.PERMISSION
                    CaptureStartError.SERVICE -> TranslationError.SERVICE
                }) }, finish = { sessions.finish(it) })

        fun stop(context: Context) = feature.stop(context, { sessions.stop() }, { sessions.finish(it) })
    }
}
