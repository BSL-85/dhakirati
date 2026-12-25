package com.dhakirati.app.data.prefs

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "dhakirati_settings")

data class AppSettings(
    val instructions: String = "",
    val memoryEnabled: Boolean = true,
    val autoInject: Boolean = true,
    val language: String = "ar",
    val onboardingDone: Boolean = false,
    val activeProjectId: Long = -1L,
    val activePersonaId: Long = -1L,
    val injectOnlyFirstTurn: Boolean = false
)

class SettingsDataStore(private val context: Context) {

    companion object {
        const val MAX_INSTRUCTIONS_CHARS = 6000

        private val KEY_INSTRUCTIONS = stringPreferencesKey("instructions")
        private val KEY_MEMORY_ENABLED = booleanPreferencesKey("memory_enabled")
        private val KEY_AUTO_INJECT = booleanPreferencesKey("auto_inject")
        private val KEY_LANGUAGE = stringPreferencesKey("language")
        private val KEY_ONBOARDING_DONE = booleanPreferencesKey("onboarding_done")
        private val KEY_ACTIVE_PROJECT_ID = longPreferencesKey("active_project_id")
        private val KEY_ACTIVE_PERSONA_ID = longPreferencesKey("active_persona_id")
        private val KEY_INJECT_ONLY_FIRST_TURN = booleanPreferencesKey("inject_only_first_turn")
    }

    val settingsFlow: Flow<AppSettings> = context.dataStore.data.map { prefs ->
        AppSettings(
            instructions = prefs[KEY_INSTRUCTIONS] ?: "",
            memoryEnabled = prefs[KEY_MEMORY_ENABLED] ?: true,
            autoInject = prefs[KEY_AUTO_INJECT] ?: true,
            language = prefs[KEY_LANGUAGE] ?: "ar",
            onboardingDone = prefs[KEY_ONBOARDING_DONE] ?: false,
            activeProjectId = prefs[KEY_ACTIVE_PROJECT_ID] ?: -1L,
            activePersonaId = prefs[KEY_ACTIVE_PERSONA_ID] ?: -1L,
            injectOnlyFirstTurn = prefs[KEY_INJECT_ONLY_FIRST_TURN] ?: false
        )
    }

    suspend fun getSnapshot(): AppSettings = settingsFlow.first()

    suspend fun setInstructions(text: String) {
        val clipped = text.take(MAX_INSTRUCTIONS_CHARS)
        context.dataStore.edit { it[KEY_INSTRUCTIONS] = clipped }
    }

    suspend fun setMemoryEnabled(enabled: Boolean) {
        context.dataStore.edit { it[KEY_MEMORY_ENABLED] = enabled }
    }

    suspend fun setAutoInject(enabled: Boolean) {
        context.dataStore.edit { it[KEY_AUTO_INJECT] = enabled }
    }

    suspend fun setLanguage(lang: String) {
        context.dataStore.edit { it[KEY_LANGUAGE] = lang }
    }

    suspend fun setOnboardingDone(done: Boolean) {
        context.dataStore.edit { it[KEY_ONBOARDING_DONE] = done }
    }

    suspend fun setActiveProjectId(id: Long) {
        context.dataStore.edit { it[KEY_ACTIVE_PROJECT_ID] = id }
    }

    suspend fun setActivePersonaId(id: Long) {
        context.dataStore.edit { it[KEY_ACTIVE_PERSONA_ID] = id }
    }

    suspend fun setInjectOnlyFirstTurn(onlyFirst: Boolean) {
        context.dataStore.edit { it[KEY_INJECT_ONLY_FIRST_TURN] = onlyFirst }
    }

    suspend fun clearUserData() {
        context.dataStore.edit { prefs ->
            prefs[KEY_INSTRUCTIONS] = ""
            prefs[KEY_ACTIVE_PROJECT_ID] = -1L
            prefs[KEY_ACTIVE_PERSONA_ID] = -1L
            prefs[KEY_MEMORY_ENABLED] = true
            prefs[KEY_AUTO_INJECT] = true
            prefs[KEY_INJECT_ONLY_FIRST_TURN] = false
        }
    }
}
