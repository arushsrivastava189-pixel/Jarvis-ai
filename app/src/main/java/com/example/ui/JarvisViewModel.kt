package com.example.ui

import android.app.Application
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.R
import com.example.ai.JarvisAiService
import com.example.ai.JarvisAiStreamEvent
import com.example.ai.JarvisStructuredReply
import com.example.ai.JarvisTaskAction
import com.example.ai.isFirebaseConfigured
import com.example.ai.safeAuthOrNull
import com.example.data.JarvisPreferencesRepository
import com.example.data.JarvisSettings
import com.example.data.JarvisTask
import com.example.data.TaskRepository
import com.example.device.DeviceActionExecutor
import com.example.device.DeviceActionResult
import com.example.overlay.JarvisOverlayService
import com.example.ui.components.ReactorMode
import com.example.voice.JarvisVoiceEngine
import com.example.voice.VoiceOption
import com.google.firebase.ai.type.Content
import com.google.firebase.ai.type.content
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

private const val TAG = "JarvisViewModel"
private const val MAX_HISTORY_ITEMS = 16

data class ChatTurn(
    val id: String = UUID.randomUUID().toString(),
    val isUser: Boolean,
    val text: String,
)

data class JarvisUiState(
    val reactorMode: ReactorMode = ReactorMode.IDLE,
    val rmsLevel: Float = 0f,
    val liveUserSubtitle: String = "",
    val liveJarvisSubtitle: String = "",
    val isStreamingReply: Boolean = false,
    val transcriptHistory: List<ChatTurn> = emptyList(),
    val settings: JarvisSettings = JarvisSettings(),
    val availableVoices: List<VoiceOption> = emptyList(),
    val ttsReady: Boolean = false,
    val ttsStatus: String = "Initializing vocal core…",
    val activeModelName: String = "gemini-4-hydrogen",
    val errorMessage: String? = null,
    val isSettingsOpen: Boolean = false,
    val isLanguageSheetOpen: Boolean = false,
    val isOverlayActive: Boolean = false,
)

class JarvisViewModel @JvmOverloads constructor(
    application: Application,
) : AndroidViewModel(application) {

    private val preferences = JarvisPreferencesRepository(application)
    private val aiService = JarvisAiService()
    private val voiceEngine = JarvisVoiceEngine(application)
    private val taskRepository = TaskRepository(application)

    private val conversationHistory = mutableListOf<Content>()
    private var activeAiJob: Job? = null

    private val welcomeText = application.getString(R.string.welcome_message)

    private val _uiState = MutableStateFlow(
        JarvisUiState(
            liveJarvisSubtitle = welcomeText,
            transcriptHistory = listOf(ChatTurn(isUser = false, text = welcomeText)),
        )
    )
    val uiState: StateFlow<JarvisUiState> = _uiState.asStateFlow()

    private var latestTasksSnapshot: List<JarvisTask> = emptyList()

    init {
        observeEngineAndPreferences()
    }

    fun updateCachedTasks(tasks: List<JarvisTask>) {
        latestTasksSnapshot = tasks
    }

    private fun observeEngineAndPreferences() {
        viewModelScope.launch {
            combine(
                preferences.settings,
                voiceEngine.isListening,
                voiceEngine.isSpeaking,
                voiceEngine.rmsLevel,
                voiceEngine.partialTranscript,
            ) { settings, listening, speaking, rms, partial ->
                EngineSnapshot(settings, listening, speaking, rms, partial)
            }.collect { snap ->
                voiceEngine.applyVoiceConfig(
                    voiceName = snap.settings.preferredVoiceName,
                    pitch = snap.settings.voicePitch,
                    rate = snap.settings.speechRate,
                    languageCode = snap.settings.selectedLanguageCode,
                )

                _uiState.update { current ->
                    val computedMode = when {
                        snap.listening -> ReactorMode.LISTENING
                        current.isStreamingReply -> ReactorMode.PROCESSING
                        snap.speaking -> ReactorMode.SPEAKING
                        current.errorMessage != null -> ReactorMode.ERROR
                        else -> ReactorMode.IDLE
                    }
                    val updatedUserSubtitle = if (snap.listening && snap.partial.isNotBlank()) {
                        snap.partial
                    } else {
                        current.liveUserSubtitle
                    }
                    current.copy(
                        settings = snap.settings,
                        reactorMode = computedMode,
                        rmsLevel = snap.rms,
                        liveUserSubtitle = updatedUserSubtitle,
                    )
                }
            }
        }

        viewModelScope.launch {
            voiceEngine.availableVoices.collect { voices ->
                _uiState.update { it.copy(availableVoices = voices) }
            }
        }

        viewModelScope.launch {
            voiceEngine.ttsReady.collect { ready ->
                _uiState.update { it.copy(ttsReady = ready) }
            }
        }

        viewModelScope.launch {
            voiceEngine.ttsStatus.collect { status ->
                _uiState.update { it.copy(ttsStatus = status) }
            }
        }

        viewModelScope.launch {
            JarvisOverlayService.isRunning.collect { running ->
                _uiState.update { it.copy(isOverlayActive = running) }
            }
        }

        viewModelScope.launch {
            voiceEngine.finalTranscripts.collect { spokenText ->
                submitQuery(spokenText)
            }
        }

        viewModelScope.launch {
            voiceEngine.voiceErrors.collect { message ->
                _uiState.update {
                    it.copy(
                        errorMessage = message,
                        reactorMode = ReactorMode.ERROR,
                    )
                }
            }
        }
    }

    fun onOrbTappedWithPermission() {
        val state = _uiState.value
        when (state.reactorMode) {
            ReactorMode.LISTENING -> voiceEngine.stopListening()
            ReactorMode.SPEAKING -> {
                voiceEngine.stopSpeaking()
                startVoiceInput()
            }
            ReactorMode.PROCESSING -> {
                activeAiJob?.cancel()
                _uiState.update { it.copy(isStreamingReply = false) }
                startVoiceInput()
            }
            ReactorMode.IDLE, ReactorMode.ERROR -> startVoiceInput()
        }
    }

    fun startVoiceInput() {
        _uiState.update { it.copy(errorMessage = null) }
        voiceEngine.startListening()
    }

    fun onPermissionDenied() {
        _uiState.update {
            it.copy(
                errorMessage = getApplication<Application>().getString(R.string.mic_permission_rationale),
                reactorMode = ReactorMode.ERROR,
            )
        }
    }

    fun dismissError() {
        _uiState.update {
            it.copy(
                errorMessage = null,
                reactorMode = ReactorMode.IDLE,
            )
        }
    }

    fun speakCurrentOrText(text: String) {
        if (text.isBlank()) return
        if (_uiState.value.settings.isMuted) {
            viewModelScope.launch { preferences.setMuted(false) }
        }
        voiceEngine.speak(text)
    }

    fun submitQuery(rawInput: String) {
        val query = rawInput.trim()
        if (query.isEmpty()) return

        activeAiJob?.cancel()
        voiceEngine.stopSpeaking()

        val appContext = getApplication<Application>()
        val settings = _uiState.value.settings
        val honorific = settings.honorific
        val isSignedIn = safeAuthOrNull()?.currentUser != null

        _uiState.update { state ->
            state.copy(
                errorMessage = null,
                isStreamingReply = true,
                reactorMode = ReactorMode.PROCESSING,
                liveUserSubtitle = query,
                liveJarvisSubtitle = "",
                transcriptHistory = state.transcriptHistory + ChatTurn(isUser = true, text = query),
            )
        }

        if (!isFirebaseConfigured(appContext)) {
            val localCmd = DeviceActionExecutor.tryExecuteLocalCommand(appContext, query, honorific)
            val replyText = localCmd?.first
                ?: "Cloud AI isn't linked in this APK build yet, $honorific. Local app launch commands like \"open YouTube\" still work, or export the APK from AI Studio / add GOOGLE_SERVICES_JSON to GitHub Secrets for full Gemini AI."
            val launchError = localCmd?.second?.takeIf { !it.launched }?.message
            _uiState.update { state ->
                state.copy(
                    isStreamingReply = false,
                    liveJarvisSubtitle = replyText,
                    errorMessage = launchError,
                    transcriptHistory = state.transcriptHistory + ChatTurn(isUser = false, text = replyText),
                    reactorMode = when {
                        launchError != null -> ReactorMode.ERROR
                        state.settings.isMuted -> ReactorMode.IDLE
                        else -> ReactorMode.SPEAKING
                    },
                )
            }
            if (!settings.isMuted) {
                voiceEngine.speak(replyText)
            }
            return
        }

        val historySnapshot = conversationHistory.toList()
        val tasksSnapshot = if (isSignedIn) latestTasksSnapshot else emptyList()

        activeAiJob = viewModelScope.launch {
            try {
                aiService.streamReply(
                    userMessage = query,
                    history = historySnapshot,
                    honorific = honorific,
                    languageCode = settings.selectedLanguageCode,
                    tasks = tasksSnapshot,
                    isSignedIn = isSignedIn,
                ).collect { event ->
                    when (event) {
                        is JarvisAiStreamEvent.Chunk -> {
                            _uiState.update { state ->
                                state.copy(liveJarvisSubtitle = event.partialSpokenText)
                            }
                        }

                        is JarvisAiStreamEvent.Completed -> {
                            val structured = event.reply
                            val replyText = structured.spokenReply.ifBlank {
                                "I'm afraid I received an empty transmission, $honorific."
                            }

                            val actionResult = executeStructuredAction(
                                reply = structured,
                                originalQuery = query,
                                isSignedIn = isSignedIn,
                            )

                            conversationHistory.add(content("user") { text(query) })
                            conversationHistory.add(content("model") { text(replyText) })
                            while (conversationHistory.size > MAX_HISTORY_ITEMS) {
                                conversationHistory.removeAt(0)
                            }

                            val launchError = if (actionResult != null && !actionResult.launched) {
                                actionResult.message
                            } else {
                                null
                            }

                            _uiState.update { state ->
                                state.copy(
                                    isStreamingReply = false,
                                    liveJarvisSubtitle = replyText,
                                    activeModelName = structured.modelUsed,
                                    errorMessage = launchError,
                                    transcriptHistory = state.transcriptHistory + ChatTurn(
                                        isUser = false,
                                        text = replyText,
                                    ),
                                    reactorMode = when {
                                        launchError != null -> ReactorMode.ERROR
                                        state.settings.isMuted -> ReactorMode.IDLE
                                        else -> ReactorMode.SPEAKING
                                    },
                                )
                            }

                            if (!_uiState.value.settings.isMuted) {
                                voiceEngine.speak(replyText)
                            }
                        }
                    }
                }
            } catch (e: TimeoutCancellationException) {
                Log.e(TAG, "Gemini request timed out", e)
                _uiState.update {
                    it.copy(
                        isStreamingReply = false,
                        errorMessage = "Neural link timed out, $honorific. Please try again.",
                        reactorMode = ReactorMode.ERROR,
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Gemini inference failed", e)
                val msg = e.localizedMessage?.takeIf { it.isNotBlank() }
                    ?: "Communication with the neural core failed."
                _uiState.update {
                    it.copy(
                        isStreamingReply = false,
                        errorMessage = msg,
                        reactorMode = ReactorMode.ERROR,
                    )
                }
            }
        }
    }

    private suspend fun executeStructuredAction(
        reply: JarvisStructuredReply,
        originalQuery: String,
        isSignedIn: Boolean,
    ): DeviceActionResult? {
        val context = getApplication<Application>()
        return when (reply.action) {
            JarvisTaskAction.NONE -> null
            JarvisTaskAction.OPEN_APP -> {
                val target = reply.actionTarget.ifBlank { originalQuery }
                DeviceActionExecutor.openApp(context, target)
            }
            JarvisTaskAction.OPEN_URL -> {
                DeviceActionExecutor.openUrl(context, reply.actionTarget)
            }
            JarvisTaskAction.WEB_SEARCH -> {
                val searchQuery = reply.actionTarget.ifBlank { originalQuery }
                DeviceActionExecutor.webSearch(context, searchQuery)
            }
            JarvisTaskAction.OPEN_SETTING -> {
                DeviceActionExecutor.openSetting(context, reply.actionTarget)
            }
            JarvisTaskAction.ADD_TASK -> {
                if (isSignedIn && reply.taskTitle.isNotBlank()) {
                    taskRepository.addTask(
                        title = reply.taskTitle,
                        notes = reply.taskNotes,
                        priority = reply.taskPriority,
                        category = reply.taskCategory,
                    )
                }
                null
            }
            JarvisTaskAction.COMPLETE_TASK -> {
                if (isSignedIn && reply.targetTaskId.isNotBlank()) {
                    taskRepository.setTaskCompleted(reply.targetTaskId, true)
                }
                null
            }
            JarvisTaskAction.DELETE_TASK -> {
                if (isSignedIn && reply.targetTaskId.isNotBlank()) {
                    taskRepository.deleteTask(reply.targetTaskId)
                }
                null
            }
        }
    }

    fun toggleMute() {
        val nextMuted = !_uiState.value.settings.isMuted
        if (nextMuted) {
            voiceEngine.stopSpeaking()
        }
        viewModelScope.launch {
            preferences.setMuted(nextMuted)
        }
    }

    fun openSettings() {
        _uiState.update { it.copy(isSettingsOpen = true) }
    }

    fun closeSettings() {
        _uiState.update { it.copy(isSettingsOpen = false) }
    }

    fun openLanguageSheet() {
        _uiState.update { it.copy(isLanguageSheetOpen = true) }
    }

    fun closeLanguageSheet() {
        _uiState.update { it.copy(isLanguageSheetOpen = false) }
    }

    fun selectLanguage(languageCode: String) {
        viewModelScope.launch {
            preferences.setSelectedLanguageCode(languageCode)
        }
    }

    fun updatePitch(pitch: Float) {
        viewModelScope.launch { preferences.setVoicePitch(pitch) }
    }

    fun updateSpeechRate(rate: Float) {
        viewModelScope.launch { preferences.setSpeechRate(rate) }
    }

    fun selectVoice(voiceName: String) {
        viewModelScope.launch { preferences.setPreferredVoiceName(voiceName) }
    }

    fun updateHonorific(honorific: String) {
        viewModelScope.launch { preferences.setHonorific(honorific) }
    }

    fun testVoiceSynthesis() {
        val honorific = _uiState.value.settings.honorific
        if (_uiState.value.settings.isMuted) {
            viewModelScope.launch { preferences.setMuted(false) }
        }
        voiceEngine.speak("All systems nominal, $honorific. Vocal synthesis calibration is online.")
    }

    fun clearHistory() {
        activeAiJob?.cancel()
        voiceEngine.stopSpeaking()
        conversationHistory.clear()
        val honorific = _uiState.value.settings.honorific
        val resetGreeting = "Memory banks cleared, $honorific. Ready for new instructions."
        _uiState.update {
            it.copy(
                isStreamingReply = false,
                errorMessage = null,
                liveUserSubtitle = "",
                liveJarvisSubtitle = resetGreeting,
                transcriptHistory = listOf(ChatTurn(isUser = false, text = resetGreeting)),
                reactorMode = ReactorMode.IDLE,
            )
        }
    }

    override fun onCleared() {
        super.onCleared()
        voiceEngine.release()
    }

    private data class EngineSnapshot(
        val settings: JarvisSettings,
        val listening: Boolean,
        val speaking: Boolean,
        val rms: Float,
        val partial: String,
    )
}
