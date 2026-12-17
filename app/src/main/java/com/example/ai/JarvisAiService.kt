package com.example.ai

import android.util.Log
import com.example.data.JarvisTask
import com.example.data.LanguageCatalog
import com.example.data.TaskCategory
import com.example.data.TaskPriority
import com.google.firebase.Firebase
import com.google.firebase.ai.GenerativeModel
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.Content
import com.google.firebase.ai.type.QuotaExceededException
import com.google.firebase.ai.type.RequestTimeoutException
import com.google.firebase.ai.type.Schema
import com.google.firebase.ai.type.ServerException
import com.google.firebase.ai.type.ThinkingLevel
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.generationConfig
import com.google.firebase.ai.type.thinkingConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.withTimeout
import org.json.JSONObject

private const val TAG = "JarvisAiService"
private const val PRIMARY_MODEL = "gemini-4-hydrogen"
private const val FALLBACK_MODEL = "gemini-3.5-flash-lite"
private const val PRIMARY_TIMEOUT_MS = 25_000L
private const val FALLBACK_TIMEOUT_MS = 35_000L

private val TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:429|503|504)\\b")
private val NON_TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:400|401|403)\\b")
private val TRANSIENT_SERVER_ERROR_PHRASES = listOf(
    "unavailable",
    "overloaded",
    "high demand",
    "resource exhausted",
    "resource_exhausted",
    "quota",
    "rate limit",
    "too many requests",
    "deadline exceeded",
)

enum class JarvisTaskAction {
    NONE,
    ADD_TASK,
    COMPLETE_TASK,
    DELETE_TASK,
    OPEN_APP,
    OPEN_URL,
    WEB_SEARCH,
    OPEN_SETTING,
}

data class JarvisStructuredReply(
    val spokenReply: String,
    val action: JarvisTaskAction = JarvisTaskAction.NONE,
    val actionTarget: String = "",
    val taskTitle: String = "",
    val taskNotes: String = "",
    val taskPriority: TaskPriority = TaskPriority.NORMAL,
    val taskCategory: TaskCategory = TaskCategory.GENERAL,
    val targetTaskId: String = "",
    val modelUsed: String = PRIMARY_MODEL,
)

sealed interface JarvisAiStreamEvent {
    data class Chunk(val partialSpokenText: String) : JarvisAiStreamEvent
    data class Completed(val reply: JarvisStructuredReply) : JarvisAiStreamEvent
}

class JarvisAiService {

    private var cachedConfigKey: String? = null
    private var cachedPrimary: GenerativeModel? = null
    private var cachedFallback: GenerativeModel? = null

    private val responseSchema = Schema.obj(
        properties = mapOf(
            "spokenReply" to Schema.string(
                description = "The concise, spoken response in plain prose (no markdown, bullets, or emojis)."
            ),
            "action" to Schema.enumeration(
                values = listOf(
                    "NONE",
                    "ADD_TASK",
                    "COMPLETE_TASK",
                    "DELETE_TASK",
                    "OPEN_APP",
                    "OPEN_URL",
                    "WEB_SEARCH",
                    "OPEN_SETTING",
                ),
                description = "Action for J.A.R.V.I.S. to execute on the device or task list."
            ),
            "actionTarget" to Schema.string(
                description = "Target app name (e.g. 'youtube', 'youtube: <query>', 'chrome', 'maps', 'camera', 'settings', 'spotify', 'instagram', 'whatsapp', 'calculator', 'clock'), full URL for OPEN_URL, search query for WEB_SEARCH, or setting name for OPEN_SETTING.",
                nullable = true,
            ),
            "taskTitle" to Schema.string(
                description = "Short title of the task to create when action is ADD_TASK.",
                nullable = true,
            ),
            "taskNotes" to Schema.string(
                description = "Optional extra details when action is ADD_TASK.",
                nullable = true,
            ),
            "taskPriority" to Schema.enumeration(
                values = listOf("LOW", "NORMAL", "HIGH", "CRITICAL"),
                description = "Priority level for ADD_TASK."
            ),
            "taskCategory" to Schema.enumeration(
                values = listOf("GENERAL", "WORK", "PERSONAL", "GAMING", "STUDY"),
                description = "Category for ADD_TASK."
            ),
            "targetTaskId" to Schema.string(
                description = "Exact ID of an existing task when action is COMPLETE_TASK or DELETE_TASK.",
                nullable = true,
            ),
        ),
        optionalProperties = listOf("actionTarget", "taskTitle", "taskNotes", "targetTaskId"),
    )

    private fun buildSystemInstruction(honorific: String, languageCode: String): Content {
        val langInfo = LanguageCatalog.findByCode(languageCode)
        val languageDirective = if (languageCode == LanguageCatalog.AUTO_DETECT_CODE) {
            "Always detect the language of the user's latest message and reply fluently in that exact same language."
        } else {
            "Always respond fluently in ${langInfo.englishName} (${langInfo.nativeName}, locale ${langInfo.code})."
        }

        return content {
            text(
                "You are J.A.R.V.I.S., a polite, dryly witty, calm tactical AI assistant integrated directly into the user's Android device. " +
                    "Address the user respectfully as \"$honorific\" where natural. " +
                    "$languageDirective " +
                    "Keep spokenReply concise, clear, and natural for speech—1 to 3 short sentences unless detailed depth is requested. " +
                    "Never use markdown, asterisks, bullet points, or emojis inside spokenReply. " +
                    "IMPORTANT CAPABILITIES: You CAN launch Android apps, open websites, run web searches, and open device settings! " +
                    "If the user asks to open an app (such as YouTube, Chrome, Maps, Camera, Settings, Spotify, Instagram, WhatsApp, Calculator, Clock, Play Store), set action=\"OPEN_APP\" and actionTarget to the app name (or 'youtube: <search>' if they ask to search/play something on YouTube) and confirm enthusiastically in spokenReply (e.g. 'Opening YouTube for you now, $honorific.'). " +
                    "If the user asks to open a website, set action=\"OPEN_URL\" and actionTarget to the URL. " +
                    "If the user asks to search Google or look something up online, set action=\"WEB_SEARCH\" and actionTarget to the search query. " +
                    "If the user asks to open Wi-Fi, Bluetooth, Sound, Display, Battery, or System settings, set action=\"OPEN_SETTING\" and actionTarget to the setting name. " +
                    "If the user asks to add, complete, or remove a task/reminder/mission, set action to ADD_TASK, COMPLETE_TASK, or DELETE_TASK accordingly."
            )
        }
    }

    private fun createModel(
        modelName: String,
        level: ThinkingLevel,
        honorific: String,
        languageCode: String,
    ): GenerativeModel = Firebase.ai.generativeModel(
        modelName = modelName,
        generationConfig = generationConfig {
            responseMimeType = "application/json"
            responseSchema = this@JarvisAiService.responseSchema
            maxOutputTokens = 4096
            temperature = 0.7f
            thinkingConfig = thinkingConfig {
                thinkingLevel = level
            }
        },
        systemInstruction = buildSystemInstruction(honorific, languageCode),
    )

    private fun getModels(honorific: String, languageCode: String): Pair<GenerativeModel, GenerativeModel> {
        val cleanHonorific = honorific.ifBlank { "Sir" }
        val cleanLang = languageCode.ifBlank { "en-GB" }
        val key = "$cleanHonorific|$cleanLang"
        val existingPrimary = cachedPrimary
        val existingFallback = cachedFallback
        if (cachedConfigKey == key && existingPrimary != null && existingFallback != null) {
            return existingPrimary to existingFallback
        }
        val primary = createModel(PRIMARY_MODEL, ThinkingLevel.LOW, cleanHonorific, cleanLang)
        val fallback = createModel(FALLBACK_MODEL, ThinkingLevel.MINIMAL, cleanHonorific, cleanLang)
        cachedConfigKey = key
        cachedPrimary = primary
        cachedFallback = fallback
        return primary to fallback
    }

    private fun isTransientAiFailure(e: Exception): Boolean {
        if (e is RequestTimeoutException || e is QuotaExceededException) {
            return true
        }
        if (e is ServerException) {
            val message = e.message.orEmpty().lowercase()
            if ("app check" in message || NON_TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message)) {
                return false
            }
            return TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message) ||
                TRANSIENT_SERVER_ERROR_PHRASES.any { phrase -> phrase in message }
        }
        return false
    }

    private fun buildContextualPrompt(
        userMessage: String,
        tasks: List<JarvisTask>,
        isSignedIn: Boolean,
    ): String {
        if (!isSignedIn) {
            return "User message: $userMessage\n[Task Sync Status: Not signed in. Note: You CAN still open apps/URLs/searches/settings even when not signed in. Only persistent cloud tasks require Google Sign-In on the Tasks tab.]"
        }
        val taskSummary = if (tasks.isEmpty()) {
            "No active tasks."
        } else {
            tasks.take(20).joinToString("; ") { t ->
                val state = if (t.completed) "DONE" else "OPEN"
                "id=${t.id} | title=${t.title} | priority=${t.priority} | category=${t.category} | status=$state"
            }
        }
        return "Current user tasks: [$taskSummary]\nUser message: $userMessage"
    }

    private fun extractPartialSpokenReply(rawJsonSoFar: String): String {
        val keyIndex = rawJsonSoFar.indexOf("\"spokenReply\"")
        if (keyIndex < 0) return ""
        val colonIndex = rawJsonSoFar.indexOf(':', keyIndex + 13)
        if (colonIndex < 0) return ""
        val quoteStart = rawJsonSoFar.indexOf('"', colonIndex + 1)
        if (quoteStart < 0) return ""
        val sb = StringBuilder()
        var i = quoteStart + 1
        while (i < rawJsonSoFar.length) {
            val c = rawJsonSoFar[i]
            if (c == '\\' && i + 1 < rawJsonSoFar.length) {
                val next = rawJsonSoFar[i + 1]
                when (next) {
                    'n' -> sb.append(' ')
                    't' -> sb.append(' ')
                    '"' -> sb.append('"')
                    '\\' -> sb.append('\\')
                    else -> sb.append(next)
                }
                i += 2
                continue
            }
            if (c == '"') break
            sb.append(c)
            i++
        }
        return sb.toString()
    }

    private fun optCleanString(obj: JSONObject, key: String): String {
        if (!obj.has(key) || obj.isNull(key)) return ""
        return obj.optString(key, "").trim()
    }

    private fun parseStructuredReply(jsonString: String, modelUsed: String): JarvisStructuredReply {
        val obj = JSONObject(jsonString)
        val spoken = optCleanString(obj, "spokenReply")
        val actionRaw = optCleanString(obj, "action").ifEmpty { "NONE" }
        val action = runCatching { JarvisTaskAction.valueOf(actionRaw) }.getOrDefault(JarvisTaskAction.NONE)
        return JarvisStructuredReply(
            spokenReply = spoken,
            action = action,
            actionTarget = optCleanString(obj, "actionTarget"),
            taskTitle = optCleanString(obj, "taskTitle"),
            taskNotes = optCleanString(obj, "taskNotes"),
            taskPriority = TaskPriority.fromRaw(optCleanString(obj, "taskPriority")),
            taskCategory = TaskCategory.fromRaw(optCleanString(obj, "taskCategory")),
            targetTaskId = optCleanString(obj, "targetTaskId"),
            modelUsed = modelUsed,
        )
    }

    fun streamReply(
        userMessage: String,
        history: List<Content>,
        honorific: String,
        languageCode: String,
        tasks: List<JarvisTask>,
        isSignedIn: Boolean,
    ): Flow<JarvisAiStreamEvent> = flow {
        val (primary, fallback) = getModels(honorific, languageCode)
        val contextualPrompt = buildContextualPrompt(userMessage, tasks, isSignedIn)

        suspend fun runStream(model: GenerativeModel): String {
            val chat = model.startChat(history = history)
            val buffer = StringBuilder()
            chat.sendMessageStream(contextualPrompt).collect { chunk ->
                val delta = chunk.text
                if (!delta.isNullOrEmpty()) {
                    buffer.append(delta)
                    val partial = extractPartialSpokenReply(buffer.toString())
                    if (partial.isNotEmpty()) {
                        emit(JarvisAiStreamEvent.Chunk(partial))
                    }
                }
            }
            return buffer.toString().trim()
        }

        var primaryFailure: Exception? = null
        var primaryJson: String? = null
        try {
            primaryJson = withTimeout(PRIMARY_TIMEOUT_MS) {
                runStream(primary)
            }
        } catch (e: TimeoutCancellationException) {
            currentCoroutineContext().ensureActive()
            Log.w(TAG, "Primary model timed out after ${PRIMARY_TIMEOUT_MS}ms; falling back", e)
            primaryFailure = e
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (!isTransientAiFailure(e)) {
                throw e
            }
            Log.w(TAG, "Primary model hit transient error; falling back", e)
            primaryFailure = e
        }

        val finalJson: String
        val usedModel: String
        if (primaryFailure == null && !primaryJson.isNullOrBlank()) {
            finalJson = primaryJson
            usedModel = PRIMARY_MODEL
        } else {
            finalJson = withTimeout(FALLBACK_TIMEOUT_MS) {
                runStream(fallback)
            }
            usedModel = FALLBACK_MODEL
        }

        if (finalJson.isBlank()) {
            emit(
                JarvisAiStreamEvent.Completed(
                    JarvisStructuredReply(
                        spokenReply = "I received an empty transmission, $honorific.",
                        modelUsed = usedModel,
                    )
                )
            )
            return@flow
        }

        val parsed = parseStructuredReply(finalJson, usedModel)
        emit(JarvisAiStreamEvent.Completed(parsed))
    }
}
