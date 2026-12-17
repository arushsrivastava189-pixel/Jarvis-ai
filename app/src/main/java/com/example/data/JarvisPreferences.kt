package com.example.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.jarvisDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "jarvis_preferences"
)

data class JarvisSettings(
    val isMuted: Boolean = false,
    val voicePitch: Float = 0.85f,
    val speechRate: Float = 0.96f,
    val preferredVoiceName: String = "",
    val honorific: String = "Sir",
    val selectedLanguageCode: String = "en-GB",
)

class JarvisPreferencesRepository(private val context: Context) {

    private object Keys {
        val IS_MUTED = booleanPreferencesKey("is_muted")
        val VOICE_PITCH = floatPreferencesKey("voice_pitch")
        val SPEECH_RATE = floatPreferencesKey("speech_rate")
        val PREFERRED_VOICE_NAME = stringPreferencesKey("preferred_voice_name")
        val HONORIFIC = stringPreferencesKey("honorific")
        val SELECTED_LANGUAGE_CODE = stringPreferencesKey("selected_language_code")
    }

    val settings: Flow<JarvisSettings> = context.jarvisDataStore.data.map { prefs ->
        JarvisSettings(
            isMuted = prefs[Keys.IS_MUTED] ?: false,
            voicePitch = (prefs[Keys.VOICE_PITCH] ?: 0.85f).coerceIn(0.60f, 1.30f),
            speechRate = (prefs[Keys.SPEECH_RATE] ?: 0.96f).coerceIn(0.70f, 1.40f),
            preferredVoiceName = prefs[Keys.PREFERRED_VOICE_NAME] ?: "",
            honorific = prefs[Keys.HONORIFIC]?.takeIf { it.isNotBlank() } ?: "Sir",
            selectedLanguageCode = prefs[Keys.SELECTED_LANGUAGE_CODE]?.takeIf { it.isNotBlank() } ?: "en-GB",
        )
    }

    suspend fun setMuted(muted: Boolean) {
        context.jarvisDataStore.edit { it[Keys.IS_MUTED] = muted }
    }

    suspend fun setVoicePitch(pitch: Float) {
        context.jarvisDataStore.edit { it[Keys.VOICE_PITCH] = pitch.coerceIn(0.60f, 1.30f) }
    }

    suspend fun setSpeechRate(rate: Float) {
        context.jarvisDataStore.edit { it[Keys.SPEECH_RATE] = rate.coerceIn(0.70f, 1.40f) }
    }

    suspend fun setPreferredVoiceName(voiceName: String) {
        context.jarvisDataStore.edit { it[Keys.PREFERRED_VOICE_NAME] = voiceName }
    }

    suspend fun setHonorific(honorific: String) {
        val sanitized = honorific.trim().take(24).ifEmpty { "Sir" }
        context.jarvisDataStore.edit { it[Keys.HONORIFIC] = sanitized }
    }

    suspend fun setSelectedLanguageCode(code: String) {
        val sanitized = code.trim().ifEmpty { "en-GB" }
        context.jarvisDataStore.edit { it[Keys.SELECTED_LANGUAGE_CODE] = sanitized }
    }
}
