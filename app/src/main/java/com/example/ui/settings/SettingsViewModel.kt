package com.example.ui.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.preferences.SettingsRepository
import com.example.data.repository.HistoryRepository
import com.example.data.repository.VideoHistoryRepository
import com.example.domain.model.AppLanguage
import com.example.domain.model.SpeedUnit
import com.example.domain.model.TextSizeOption
import com.example.domain.model.ThemeMode
import com.example.domain.model.UserPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class SettingsViewModel(
    private val settingsRepository: SettingsRepository,
    private val historyRepositoryProvider: () -> HistoryRepository,
    private val videoHistoryRepositoryProvider: () -> VideoHistoryRepository
) : ViewModel() {

    private val _hasLoadedPreferences = MutableStateFlow(false)
    val hasLoadedPreferences: StateFlow<Boolean> = _hasLoadedPreferences.asStateFlow()

    val preferences: StateFlow<UserPreferences> = settingsRepository.preferencesFlow
        .onEach { _hasLoadedPreferences.value = true }
        .catch {
            _hasLoadedPreferences.value = true
            emit(UserPreferences())
        }
        .stateIn(viewModelScope, SharingStarted.Eagerly, UserPreferences())

    // Lazily subscribe to Room history counts only when SettingsScreen actually collects historyCount
    val historyCount: StateFlow<Int> by lazy {
        combine(
            historyRepositoryProvider().resultCount.catch { emit(0) },
            videoHistoryRepositoryProvider().resultCount.catch { emit(0) }
        ) { speedCount, videoCount ->
            speedCount + videoCount
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 0)
    }

    fun setThemeMode(mode: ThemeMode) {
        viewModelScope.launch { settingsRepository.setThemeMode(mode) }
    }

    fun setLanguage(language: AppLanguage) {
        viewModelScope.launch { settingsRepository.setLanguage(language) }
    }

    fun setTextSize(option: TextSizeOption) {
        viewModelScope.launch { settingsRepository.setTextSize(option) }
    }

    fun setSpeedUnit(unit: SpeedUnit) {
        viewModelScope.launch { settingsRepository.setSpeedUnit(unit) }
    }

    fun setReduceAnimations(enabled: Boolean) {
        viewModelScope.launch { settingsRepository.setReduceAnimations(enabled) }
    }

    fun setSaveLocation(enabled: Boolean) {
        viewModelScope.launch { settingsRepository.setSaveLocation(enabled) }
    }

    fun clearHistory() {
        viewModelScope.launch {
            runCatching { historyRepositoryProvider().clearAll() }
            runCatching { videoHistoryRepositoryProvider().clearAll() }
        }
    }

    fun replayOnboarding() {
        viewModelScope.launch { settingsRepository.setOnboardingCompleted(false) }
    }

    fun completeOnboarding() {
        viewModelScope.launch { settingsRepository.setOnboardingCompleted(true) }
    }
}
