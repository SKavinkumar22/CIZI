package com.cizi.assistant.voice

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.speech.tts.Voice
import com.cizi.assistant.R
import com.cizi.assistant.ai.GeminiProtocol

/** Activity-owned. Public operations and recognition callbacks run on the main thread. */
class NativeVoice(private val context: Context, private val changed: () -> Unit) {
    val prefs = VoicePreferences(context)
    private val main = Handler(Looper.getMainLooper())
    private val audio = context.getSystemService(AudioManager::class.java)
    private val lifetime = VoiceSession()
    private var recognizer: SpeechRecognizer? = null
    private var engine: TextToSpeech? = null
    private var focus: AudioFocusRequest? = null
    private var timeout: Runnable? = null
    private var closed = false
    private var initialized = false
    private var initializationFailed = false
    var phase = Phase.IDLE
        private set
    var status = R.string.voice_idle
        private set
    var partial = ""
        private set
    var amplitude: Float? = null
        private set
    var outputDiagnostic = ""
        private set
    var playbackDiagnostic = ""
        private set
    val capturing get() = lifetime.work == VoiceSession.Work.RECOGNITION
    val playing get() = lifetime.work == VoiceSession.Work.PLAYBACK
    val micGranted get() = context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
    val onDevice get() = Build.VERSION.SDK_INT >= 31 &&
        runCatching { SpeechRecognizer.isOnDeviceRecognitionAvailable(context) }.getOrDefault(false)
    val systemRecognizer get() = runCatching { SpeechRecognizer.isRecognitionAvailable(context) }.getOrDefault(false)
    val ttsStatus get() = when {
        initializationFailed -> R.string.voice_tts_missing
        initialized && installedVoices().isEmpty() -> R.string.voice_no_packages
        initialized -> R.string.voice_ready
        else -> R.string.voice_initializing
    }

    fun initializeTts() {
        if (closed || engine != null) return
        initializationFailed = false
        engine = try {
            TextToSpeech(context.applicationContext) { code ->
                main.post {
                    if (closed) return@post
                    initialized = code == TextToSpeech.SUCCESS
                    initializationFailed = !initialized
                    if (initialized) engine?.setOnUtteranceProgressListener(playbackEvents)
                    changed()
                }
            }
        } catch (_: RuntimeException) {
            initializationFailed = true
            changed()
            null
        }
    }

    fun installedVoices(): List<Voice> {
        if (!initialized) return emptyList()
        return runCatching {
            engine?.voices.orEmpty().filter {
                VoicePolicy.offlineOutput(initialized, it.isNetworkConnectionRequired,
                    TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED in it.features.orEmpty())
            }.sortedWith(compareBy<Voice> { it.locale.language != "ta" && it.locale.toLanguageTag() != "en-IN" }
                .thenBy { !it.name.contains(Regex("""female|woman""", RegexOption.IGNORE_CASE)) }
                .thenByDescending { it.quality }.thenBy { it.name })
        }.getOrDefault(emptyList())
    }

    private fun state(next: Phase, message: Int) {
        phase = next
        status = message
        if (!capturing) amplitude = null
        changed()
    }

    fun showError(message: Int) = state(Phase.ERROR, message)

    private fun claimFocus(id: Long, work: VoiceSession.Work): Boolean {
        val service = audio ?: return false
        val request = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
            .setAudioAttributes(attributes)
            .setOnAudioFocusChangeListener({ change ->
                if (change < 0 && lifetime.accepts(id, work)) cancel()
            }, main).build()
        return runCatching {
            if (service.requestAudioFocus(request) != AudioManager.AUDIOFOCUS_REQUEST_GRANTED) false
            else { focus = request; true }
        }.getOrDefault(false)
    }

    private fun deadline(id: Long, work: VoiceSession.Work, delay: Long) {
        timeout?.let(main::removeCallbacks)
        timeout = Runnable {
            if (lifetime.accepts(id, work)) fail(R.string.voice_timeout)
        }.also { main.postDelayed(it, delay) }
    }

    fun listen(online: Boolean, recognizedServiceConsent: Boolean, transcript: (String) -> Unit) {
        if (closed || capturing) return
        val route = VoicePolicy.recognition(onDevice, systemRecognizer, online, recognizedServiceConsent)
        val access = VoicePolicy.micAccess(route, micGranted)
        if (access == MicAccess.BLOCKED) {
            state(Phase.OFFLINE, if (route == RecognitionRoute.BLOCKED) R.string.voice_local_unavailable else R.string.voice_recognizer_missing)
            return
        }
        if (access != MicAccess.READY) {
            showError(R.string.voice_permission_denied)
            return
        }
        release()
        val id = lifetime.start(VoiceSession.Work.RECOGNITION)
        if (!claimFocus(id, VoiceSession.Work.RECOGNITION)) {
            fail(R.string.voice_audio_busy)
            return
        }
        partial = ""
        try {
            val listener = if (route == RecognitionRoute.ON_DEVICE && Build.VERSION.SDK_INT >= 31)
                SpeechRecognizer.createOnDeviceSpeechRecognizer(context)
            else SpeechRecognizer.createSpeechRecognizer(context)
            recognizer = listener
            listener.setRecognitionListener(object : RecognitionListener {
                private fun current() = lifetime.accepts(id, VoiceSession.Work.RECOGNITION)
                private fun text(results: Bundle?) = VoicePolicy.transcript(
                    results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull(),
                    GeminiProtocol.MAX_TURN_CHARS
                )
                override fun onReadyForSpeech(params: Bundle?) {
                    if (current()) state(Phase.LISTENING, R.string.voice_listening)
                }
                override fun onBeginningOfSpeech() = Unit
                override fun onRmsChanged(rmsdB: Float) {
                    if (current() && rmsdB.isFinite()) {
                        amplitude = ((rmsdB + 2f) / 12f).coerceIn(0f, 1f)
                        changed()
                    }
                }
                override fun onBufferReceived(buffer: ByteArray?) = Unit
                override fun onEndOfSpeech() {
                    if (current()) state(Phase.PROCESSING, R.string.voice_processing)
                }
                override fun onPartialResults(partialResults: Bundle?) {
                    if (current()) { partial = text(partialResults); changed() }
                }
                override fun onResults(results: Bundle?) {
                    if (!current()) return
                    val final = text(results)
                    release()
                    if (final.isBlank()) showError(R.string.voice_no_speech)
                    else {
                        transcript(final)
                        state(Phase.IDLE, R.string.voice_review)
                    }
                }
                override fun onError(error: Int) {
                    if (!current()) return
                    val message = when (error) {
                        SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> R.string.voice_no_speech
                        SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> R.string.voice_network_error
                        SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> R.string.voice_permission_denied
                        SpeechRecognizer.ERROR_AUDIO, SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> R.string.voice_audio_busy
                        SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED, SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE -> R.string.voice_language_missing
                        else -> R.string.voice_recognition_error
                    }
                    release()
                    state(if (message == R.string.voice_network_error) Phase.OFFLINE else Phase.ERROR, message)
                }
                override fun onEvent(eventType: Int, params: Bundle?) = Unit
            })
            state(Phase.PROCESSING, R.string.voice_preparing)
            deadline(id, VoiceSession.Work.RECOGNITION, 25_000)
            listener.startListening(Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE, prefs.language.tag)
                .putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                .putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1))
        } catch (_: RuntimeException) {
            fail(R.string.voice_recognition_error)
        }
    }

    fun stopListening() {
        if (!capturing) return
        state(Phase.PROCESSING, R.string.voice_processing)
        deadline(lifetime.generation, VoiceSession.Work.RECOGNITION, 5_000)
        runCatching { recognizer?.stopListening() }.onFailure { fail(R.string.voice_recognition_error) }
    }

    fun speak(text: String, displayName: String, pronunciation: String = prefs.pronunciation) {
        if (closed || text.isBlank()) return
        initializeTts()
        if (!initialized) {
            showError(ttsStatus)
            return
        }
        release()
        val tts = engine ?: return
        val voices = installedVoices()
        val language = VoicePolicy.outputLanguage(text)
        val preferred = prefs.preferredVoice(language)
        val selection = VoicePolicy.selectOutputVoice(language, preferred, prefs.voice,
            voices.map { VoicePolicy.OutputVoice(it.name, it.locale.language, it.locale.country) })
        val voice = voices.firstOrNull { it.name == selection?.name }
        if (voice == null) {
            outputDiagnostic = "No installed offline $language voice"
            showError(R.string.voice_no_packages)
            return
        }
        val id = lifetime.start(VoiceSession.Work.PLAYBACK)
        if (!claimFocus(id, VoiceSession.Work.PLAYBACK)) {
            fail(R.string.voice_audio_busy)
            return
        }
        val spoken = VoicePolicy.brandPronunciation(
            VoicePolicy.pronunciation(text, displayName, pronunciation), language)
            .take(TextToSpeech.getMaxSpeechInputLength())
        try {
            val accepted = tts.setVoice(voice) == TextToSpeech.SUCCESS
            val reported = tts.voice
            outputDiagnostic = "Requested: ${preferred.ifBlank { "Automatic" }} · selected: ${voice.name} · Android: ${reported?.name ?: "unreported"}" +
                if (preferred.isNotBlank() && preferred != voice.name) " · offline fallback: ${voice.name}" else ""
            changed()
            check(accepted && reported?.isNetworkConnectionRequired == false && reported?.name == voice.name)
            check(tts.setAudioAttributes(attributes) == TextToSpeech.SUCCESS)
            check(tts.setSpeechRate(prefs.rate) == TextToSpeech.SUCCESS)
            check(tts.setPitch(prefs.pitch) == TextToSpeech.SUCCESS)
            state(Phase.PROCESSING, R.string.voice_preparing_output)
            playbackDiagnostic = "Queued · ${SystemClock.elapsedRealtime()} ms uptime"
            deadline(id, VoiceSession.Work.PLAYBACK, 90_000)
            check(tts.speak(spoken, TextToSpeech.QUEUE_FLUSH,
                Bundle().apply { putFloat(TextToSpeech.Engine.KEY_PARAM_VOLUME, prefs.volume) }, id.toString()) == TextToSpeech.SUCCESS)
        } catch (_: RuntimeException) {
            fail(R.string.voice_playback_error)
        }
    }

    private val playbackEvents = object : UtteranceProgressListener() {
        private fun event(id: String?, action: () -> Unit) {
            main.post { if (id?.toLongOrNull()?.let { lifetime.accepts(it, VoiceSession.Work.PLAYBACK) } == true) action() }
        }
        override fun onStart(utteranceId: String?) = event(utteranceId) {
            playbackDiagnostic = "Started · ${SystemClock.elapsedRealtime()} ms uptime"
            state(Phase.SPEAKING, R.string.voice_speaking)
        }
        override fun onDone(utteranceId: String?) = event(utteranceId) {
            playbackDiagnostic = "Completed · ${SystemClock.elapsedRealtime()} ms uptime"
            release(); state(Phase.IDLE, R.string.voice_idle)
        }
        @Deprecated("Android legacy callback")
        override fun onError(utteranceId: String?) = event(utteranceId) {
            playbackDiagnostic = "Engine error · ${SystemClock.elapsedRealtime()} ms uptime"
            fail(R.string.voice_playback_error)
        }
        override fun onError(utteranceId: String?, errorCode: Int) = event(utteranceId) {
            playbackDiagnostic = "Engine error $errorCode · ${SystemClock.elapsedRealtime()} ms uptime"
            fail(R.string.voice_playback_error)
        }
        override fun onStop(utteranceId: String?, interrupted: Boolean) = event(utteranceId) {
            cancel()
            playbackDiagnostic = "Engine stopped · ${SystemClock.elapsedRealtime()} ms uptime"
            changed()
        }
    }

    private fun fail(message: Int) {
        release()
        showError(message)
    }

    fun cancel(notify: Boolean = true) {
        val active = lifetime.work != VoiceSession.Work.NONE
        if (active && playing) playbackDiagnostic = "Stop requested · ${SystemClock.elapsedRealtime()} ms uptime"
        release()
        if (notify && active) state(Phase.CANCELLED, R.string.voice_cancelled)
        else if (!notify) { phase = Phase.IDLE; status = R.string.voice_idle }
    }

    private fun release() {
        val wasPlaying = playing
        lifetime.end()
        timeout?.let(main::removeCallbacks)
        timeout = null
        recognizer?.let {
            runCatching { it.cancel() }
            runCatching { it.destroy() }
        }
        recognizer = null
        if (wasPlaying) runCatching { engine?.stop() }
        focus?.let { request -> runCatching { audio?.abandonAudioFocusRequest(request) } }
        focus = null
        partial = ""
        amplitude = null
    }

    fun close() {
        closed = true
        cancel(false)
        runCatching { engine?.shutdown() }
        engine = null
        main.removeCallbacksAndMessages(null)
    }

    private companion object {
        val attributes = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build()
    }
}
