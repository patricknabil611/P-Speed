package com.example.data.preferences

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.domain.model.AppLanguage
import com.example.domain.model.SpeedUnit
import com.example.domain.model.TextSizeOption
import com.example.domain.model.ThemeMode
import com.example.domain.model.UserPreferences
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map

private val Context.pspeedDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "pspeed_settings",
    corruptionHandler = ReplaceFileCorruptionHandler(
        produceNewData = { emptyPreferences() }
    )
)

class SettingsRepository(private val context: Context) {

    private object Keys {
        val THEME_MODE = stringPreferencesKey("theme_mode")
        val LANGUAGE = stringPreferencesKey("language")
        val TEXT_SIZE = stringPreferencesKey("text_size")
        val SPEED_UNIT = stringPreferencesKey("speed_unit")
        val REDUCE_ANIMATIONS = booleanPreferencesKey("reduce_animations")
        val SAVE_LOCATION = booleanPreferencesKey("save_location")
        val ONBOARDING_DONE = booleanPreferencesKey("onboarding_done")
    }

    val preferencesFlow: Flow<UserPreferences> = context.pspeedDataStore.data
        .catch { emit(emptyPreferences()) }
        .map { prefs ->
            runCatching {
                UserPreferences(
                    themeMode = prefs[Keys.THEME_MODE]?.let {
                        runCatching { ThemeMode.valueOf(it) }.getOrNull()
                    } ?: ThemeMode.SYSTEM,
                    language = AppLanguage.fromCode(prefs[Keys.LANGUAGE]),
                    textSize = prefs[Keys.TEXT_SIZE]?.let {
                        runCatching { TextSizeOption.valueOf(it) }.getOrNull()
                    } ?: TextSizeOption.DEFAULT,
                    speedUnit = prefs[Keys.SPEED_UNIT]?.let {
                        runCatching { SpeedUnit.valueOf(it) }.getOrNull()
                    } ?: SpeedUnit.MBPS,
                    reduceAnimations = prefs[Keys.REDUCE_ANIMATIONS] ?: false,
                    saveLocation = prefs[Keys.SAVE_LOCATION] ?: false,
                    hasCompletedOnboarding = prefs[Keys.ONBOARDING_DONE] ?: false
                )
            }.getOrDefault(UserPreferences())
        }

    suspend fun setThemeMode(mode: ThemeMode) {
        runCatching {
            context.pspeedDataStore.edit { it[Keys.THEME_MODE] = mode.name }
        }
    }

    suspend fun setLanguage(language: AppLanguage) {
        runCatching {
            context.pspeedDataStore.edit { it[Keys.LANGUAGE] = language.code }
        }
    }

    suspend fun setTextSize(option: TextSizeOption) {
        runCatching {
            context.pspeedDataStore.edit { it[Keys.TEXT_SIZE] = option.name }
        }
    }

    suspend fun setSpeedUnit(unit: SpeedUnit) {
        runCatching {
            context.pspeedDataStore.edit { it[Keys.SPEED_UNIT] = unit.name }
        }
    }

    suspend fun setReduceAnimations(enabled: Boolean) {
        runCatching {
            context.pspeedDataStore.edit { it[Keys.REDUCE_ANIMATIONS] = enabled }
        }
    }

    suspend fun setSaveLocation(enabled: Boolean) {
        runCatching {
            context.pspeedDataStore.edit { it[Keys.SAVE_LOCATION] = enabled }
        }
    }

    suspend fun setOnboardingCompleted(completed: Boolean) {
        runCatching {
            context.pspeedDataStore.edit { it[Keys.ONBOARDING_DONE] = completed }
        }
    }
}
