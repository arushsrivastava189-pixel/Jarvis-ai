package com.example.voice

import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.speech.tts.Voice
import android.util.Log
import com.example.data.LanguageCatalog
import java.util.Locale
import java.util.UUID
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow

private const val TAG = "JarvisVoiceEngine"

data class VoiceOption(
    val name: String,
    val displayLabel: String,
    val localeTag: String,
    val isBritish: Boolean,
)

class JarvisVoiceEngine(context: Context) {

    private val appContext = context.applicationContext
    private val mainHandler = Handler(Looper.getMainLooper())

    private val _isListening = MutableStateFlow(false)
    val isListening: StateFlow<Boolean> = _isListening.asStateFlow()

    private val _isSpeaking = MutableStateFlow(false)
    val isSpeaking: StateFlow<Boolean> = _isSpeaking.asStateFlow()

    private val _rmsLevel = MutableStateFlow(0f)
    val rmsLevel: StateFlow<Float> = _rmsLevel.asStateFlow()

    private val _partialTranscript = MutableStateFlow("")
    val partialTranscript: StateFlow<String> = _partialTranscript.asStateFlow()

    private val _availableVoices = MutableStateFlow<List<VoiceOption>>(emptyList())
    val availableVoices: StateFlow<List<VoiceOption>> = _availableVoices.asStateFlow()

    private val _ttsReady = MutableStateFlow(false)
    val ttsReady: StateFlow<Boolean> = _ttsReady.asStateFlow()

    private val _ttsStatus = MutableStateFlow("Initializing vocal core…")
    val ttsStatus: StateFlow<String> = _ttsStatus.asStateFlow()

    private val _finalTranscripts = MutableSharedFlow<String>(extraBufferCapacity = 4)
    val finalTranscripts: SharedFlow<String> = _finalTranscripts.asSharedFlow()

    private val _voiceErrors = MutableSharedFlow<String>(extraBufferCapacity = 4)
    val voiceErrors: SharedFlow<String> = _voiceErrors.asSharedFlow()

    private var speechRecognizer: SpeechRecognizer? = null
    private var textToSpeech: TextToSpeech? = null
    private var cachedInstalledVoices: Map<String, Voice> = emptyMap()

    private var currentPitch: Float = 0.85f
    private var currentRate: Float = 0.96f
    private var preferredVoiceName: String = ""
    private var currentLanguageCode: String = "en-GB"
    private var pendingSpeechText: String? = null
    private var lastSpokenCleanText: String? = null
    private var retriedWithFallbackVoice: Boolean = false

    val isSpeechRecognitionAvailable: Boolean
        get() = SpeechRecognizer.isRecognitionAvailable(appContext)

    init {
        initTextToSpeech()
    }

    private fun initTextToSpeech() {
        runCatching {
            textToSpeech = TextToSpeech(appContext) { status ->
                if (status == TextToSpeech.SUCCESS) {
                    val tts = textToSpeech ?: return@TextToSpeech
                    tts.setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_MEDIA)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                            .build()
                    )
                    configureTtsListener(tts)
                    loadInstalledVoices(tts)
                    applyVoiceConfig(preferredVoiceName, currentPitch, currentRate, currentLanguageCode)
                    _ttsReady.value = true
                    _ttsStatus.value = "Voice synthesis online"

                    val queued = pendingSpeechText
                    if (!queued.isNullOrBlank()) {
                        pendingSpeechText = null
                        speak(queued)
                    }
                } else {
                    Log.w(TAG, "TextToSpeech initialization failed with status=$status")
                    _ttsReady.value = false
                    _ttsStatus.value = "TTS engine unavailable on device (status $status)"
                }
            }
        }.onFailure { err ->
            Log.e(TAG, "Failed to construct TextToSpeech", err)
            _ttsStatus.value = "TTS engine could not initialize"
        }
    }

    private fun configureTtsListener(tts: TextToSpeech) {
        tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) {
                _isSpeaking.value = true
            }

            override fun onDone(utteranceId: String?) {
                _isSpeaking.value = false
                retriedWithFallbackVoice = false
            }

            @Deprecated("Deprecated in Java")
            override fun onError(utteranceId: String?) {
                handleUtteranceFailure()
            }

            override fun onError(utteranceId: String?, errorCode: Int) {
                Log.w(TAG, "TTS utterance error code=$errorCode")
                handleUtteranceFailure()
            }
        })
    }

    private fun handleUtteranceFailure() {
        _isSpeaking.value = false
        val retryText = lastSpokenCleanText
        if (!retriedWithFallbackVoice && !retryText.isNullOrBlank()) {
            retriedWithFallbackVoice = true
            mainHandler.post {
                val tts = textToSpeech ?: return@post
                // Reset to safest installed voice / US or default locale and retry once
                val safeVoice = cachedInstalledVoices.values.firstOrNull { !it.isNetworkConnectionRequired }
                    ?: tts.defaultVoice
                if (safeVoice != null) {
                    runCatching { tts.voice = safeVoice }
                } else {
                    tts.setLanguage(Locale.US)
                }
                tts.setPitch(currentPitch)
                tts.setSpeechRate(currentRate)
                val result = tts.speak(retryText, TextToSpeech.QUEUE_FLUSH, Bundle(), UUID.randomUUID().toString())
                if (result == TextToSpeech.ERROR) {
                    _voiceErrors.tryEmit("Device TTS could not play audio. Verify system Text-to-Speech data is installed.")
                }
            }
        }
    }

    private fun isVoiceInstalled(voice: Voice): Boolean {
        val features = voice.features ?: emptySet()
        if (TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED in features) return false
        if (features.any { it.equals("notInstalled", ignoreCase = true) }) return false
        return true
    }

    private fun loadInstalledVoices(tts: TextToSpeech) {
        val allVoices = runCatching { tts.voices }.getOrNull().orEmpty()
        val installed = allVoices
            .filter { isVoiceInstalled(it) }
            .sortedWith(
                compareBy<Voice> { it.isNetworkConnectionRequired }
                    .thenByDescending { it.locale?.country.equals("GB", ignoreCase = true) }
                    .thenByDescending { it.locale?.language.equals("en", ignoreCase = true) }
                    .thenByDescending { isLikelyMaleVoice(it) }
                    .thenBy { it.name }
            )

        cachedInstalledVoices = installed.associateBy { it.name }
        _availableVoices.value = installed
            .filter { it.locale?.language.equals("en", ignoreCase = true) }
            .take(12)
            .mapIndexed { index, voice ->
                val country = voice.locale?.country.orEmpty()
                val isGb = country.equals("GB", ignoreCase = true)
                val region = when {
                    isGb -> "UK"
                    country.isNotBlank() -> country.uppercase(Locale.ROOT)
                    else -> "EN"
                }
                val maleHint = if (isLikelyMaleVoice(voice)) " · Deep" else ""
                VoiceOption(
                    name = voice.name,
                    displayLabel = "Voice ${index + 1} ($region$maleHint)",
                    localeTag = voice.locale?.toLanguageTag().orEmpty(),
                    isBritish = isGb,
                )
            }
    }

    private fun isLikelyMaleVoice(voice: Voice): Boolean {
        val name = voice.name.lowercase(Locale.ROOT)
        val features = voice.features.orEmpty().joinToString(" ").lowercase(Locale.ROOT)
        val combined = "$name $features"
        val maleMarkers = listOf("male", "rjs", "gba", "gbd", "iom", "iob", "daniel", "arthur", "oliver", "george", "brian")
        val femaleMarkers = listOf("female", "sfg", "gbb", "gbc", "tpf", "samantha", "karen", "kate", "serena", "victoria")
        if (femaleMarkers.any { it in combined }) return false
        return maleMarkers.any { it in combined }
    }

    fun applyVoiceConfig(
        voiceName: String,
        pitch: Float,
        rate: Float,
        languageCode: String = currentLanguageCode,
    ) {
        preferredVoiceName = voiceName
        currentPitch = pitch.coerceIn(0.60f, 1.30f)
        currentRate = rate.coerceIn(0.70f, 1.40f)
        currentLanguageCode = languageCode.ifBlank { "en-GB" }

        val tts = textToSpeech ?: return
        tts.setPitch(currentPitch)
        tts.setSpeechRate(currentRate)

        val targetLocale = if (currentLanguageCode == LanguageCatalog.AUTO_DETECT_CODE) {
            Locale.UK
        } else {
            Locale.forLanguageTag(currentLanguageCode)
        }

        // If user explicitly picked a voice and we are using English, honor it
        val explicit = cachedInstalledVoices[voiceName]
        if (explicit != null && targetLocale.language.equals("en", ignoreCase = true)) {
            tts.voice = explicit
            return
        }

        // Find best installed offline voice matching target language
        val langMatch = cachedInstalledVoices.values.firstOrNull { voice ->
            val vLoc = voice.locale ?: return@firstOrNull false
            !voice.isNetworkConnectionRequired &&
                vLoc.language.equals(targetLocale.language, ignoreCase = true) &&
                (targetLocale.country.isBlank() || vLoc.country.equals(targetLocale.country, ignoreCase = true)) &&
                (!targetLocale.language.equals("en", ignoreCase = true) || isLikelyMaleVoice(voice))
        } ?: cachedInstalledVoices.values.firstOrNull { voice ->
            val vLoc = voice.locale ?: return@firstOrNull false
            !voice.isNetworkConnectionRequired &&
                vLoc.language.equals(targetLocale.language, ignoreCase = true)
        }

        if (langMatch != null) {
            tts.voice = langMatch
            return
        }

        val availability = tts.isLanguageAvailable(targetLocale)
        if (availability >= TextToSpeech.LANG_AVAILABLE) {
            tts.setLanguage(targetLocale)
            return
        }

        // Fallback gracefully to UK -> US -> defaultVoice so TTS NEVER fails silently
        val ukAvail = tts.isLanguageAvailable(Locale.UK)
        if (ukAvail >= TextToSpeech.LANG_AVAILABLE) {
            tts.setLanguage(Locale.UK)
        } else {
            val usAvail = tts.isLanguageAvailable(Locale.US)
            if (usAvail >= TextToSpeech.LANG_AVAILABLE) {
                tts.setLanguage(Locale.US)
            } else {
                tts.defaultVoice?.let { tts.voice = it }
            }
        }
    }

    fun speak(text: String) {
        val cleanText = sanitizeForSpeech(text)
        if (cleanText.isBlank()) return

        if (!_ttsReady.value || textToSpeech == null) {
            pendingSpeechText = cleanText
            return
        }

        lastSpokenCleanText = cleanText
        retriedWithFallbackVoice = false

        mainHandler.post {
            val tts = textToSpeech ?: return@post
            applyVoiceConfig(preferredVoiceName, currentPitch, currentRate, currentLanguageCode)
            val utteranceId = UUID.randomUUID().toString()
            val params = Bundle().apply {
                putFloat(TextToSpeech.Engine.KEY_PARAM_VOLUME, 1.0f)
            }
            val result = tts.speak(cleanText, TextToSpeech.QUEUE_FLUSH, params, utteranceId)
            if (result == TextToSpeech.ERROR) {
                Log.w(TAG, "tts.speak returned ERROR, retrying with default voice")
                tts.defaultVoice?.let { tts.voice = it } ?: tts.setLanguage(Locale.US)
                val retryResult = tts.speak(cleanText, TextToSpeech.QUEUE_FLUSH, params, utteranceId)
                if (retryResult == TextToSpeech.ERROR) {
                    _isSpeaking.value = false
                    _voiceErrors.tryEmit("Unable to play voice output. Please check your device TTS settings.")
                }
            }
        }
    }

    fun stopSpeaking() {
        pendingSpeechText = null
        mainHandler.post {
            runCatching { textToSpeech?.stop() }
            _isSpeaking.value = false
        }
    }

    fun startListening() {
        mainHandler.post {
            if (!isSpeechRecognitionAvailable) {
                _voiceErrors.tryEmit("Speech recognition is not available on this device. Please type your command below.")
                return@post
            }

            stopSpeakingInternal()
            destroyRecognizerInternal()

            _partialTranscript.value = ""
            _rmsLevel.value = 0f

            val recognizer = runCatching {
                SpeechRecognizer.createSpeechRecognizer(appContext)
            }.getOrNull()
            if (recognizer == null) {
                _voiceErrors.tryEmit("Speech recognizer could not bind on this device. Please type your message below.")
                return@post
            }
            speechRecognizer = recognizer
            recognizer.setRecognitionListener(object : RecognitionListener {
                override fun onReadyForSpeech(params: Bundle?) {
                    _isListening.value = true
                }

                override fun onBeginningOfSpeech() {
                    _isListening.value = true
                }

                override fun onRmsChanged(rmsdB: Float) {
                    val normalized = ((rmsdB + 2f) / 12f).coerceIn(0f, 1f)
                    _rmsLevel.value = normalized
                }

                override fun onBufferReceived(buffer: ByteArray?) = Unit

                override fun onEndOfSpeech() {
                    _isListening.value = false
                    _rmsLevel.value = 0f
                }

                override fun onError(error: Int) {
                    _isListening.value = false
                    _rmsLevel.value = 0f
                    val partial = _partialTranscript.value.trim()
                    if (partial.isNotEmpty() && error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT) {
                        _partialTranscript.value = ""
                        _finalTranscripts.tryEmit(partial)
                        return
                    }
                    _partialTranscript.value = ""
                    val message = mapSpeechError(error)
                    if (message != null) {
                        _voiceErrors.tryEmit(message)
                    }
                }

                override fun onResults(results: Bundle?) {
                    _isListening.value = false
                    _rmsLevel.value = 0f
                    val matches = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    val text = matches?.firstOrNull()?.trim().orEmpty()
                    _partialTranscript.value = ""
                    if (text.isNotEmpty()) {
                        _finalTranscripts.tryEmit(text)
                    } else {
                        _voiceErrors.tryEmit("No speech detected, Sir. Please try again.")
                    }
                }

                override fun onPartialResults(partialResults: Bundle?) {
                    val matches = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    val partial = matches?.firstOrNull()?.trim().orEmpty()
                    if (partial.isNotEmpty()) {
                        _partialTranscript.value = partial
                    }
                }

                override fun onEvent(eventType: Int, params: Bundle?) = Unit
            })

            val recognitionLang = if (currentLanguageCode == LanguageCatalog.AUTO_DETECT_CODE) {
                Locale.getDefault().toLanguageTag()
            } else {
                currentLanguageCode
            }

            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, recognitionLang)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, recognitionLang)
            }

            try {
                recognizer.startListening(intent)
                _isListening.value = true
            } catch (e: Exception) {
                Log.e(TAG, "Failed to start listening", e)
                _isListening.value = false
                _voiceErrors.tryEmit("Unable to activate microphone recognition.")
            }
        }
    }

    fun stopListening() {
        mainHandler.post {
            runCatching { speechRecognizer?.stopListening() }
            _isListening.value = false
            _rmsLevel.value = 0f
        }
    }

    private fun stopSpeakingInternal() {
        pendingSpeechText = null
        runCatching { textToSpeech?.stop() }
        _isSpeaking.value = false
    }

    private fun destroyRecognizerInternal() {
        runCatching {
            speechRecognizer?.cancel()
            speechRecognizer?.destroy()
        }
        speechRecognizer = null
    }

    private fun sanitizeForSpeech(input: String): String =
        input
            .replace(Regex("[*_`#>]"), "")
            .replace(Regex("\\s+"), " ")
            .trim()

    private fun mapSpeechError(error: Int): String? = when (error) {
        SpeechRecognizer.ERROR_AUDIO -> "Audio recording error encountered."
        SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "Microphone permission is required for voice input."
        SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT ->
            "Speech recognition network unavailable. You can type your message below."
        SpeechRecognizer.ERROR_NO_MATCH -> "I didn't quite catch that. Please tap the core and try again."
        SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> "Voice processor is busy. Please wait a moment."
        SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "Listening timed out with no speech detected."
        SpeechRecognizer.ERROR_CLIENT -> null
        else -> "Voice input encountered an error (code $error)."
    }

    fun release() {
        mainHandler.post {
            destroyRecognizerInternal()
            runCatching {
                textToSpeech?.stop()
                textToSpeech?.shutdown()
            }
            textToSpeech = null
        }
    }
}
