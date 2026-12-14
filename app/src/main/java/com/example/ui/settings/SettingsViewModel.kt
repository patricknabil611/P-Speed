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
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class SettingsViewModel(
    private val settingsRepository: SettingsRepository,
    private val historyRepository: HistoryRepository,
    private val videoHistoryRepository: VideoHistoryRepository
) : ViewModel() {

    val preferences: StateFlow<UserPreferences> = settingsRepository.preferencesFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), UserPreferences())

    val historyCount: StateFlow<Int> = combine(
        historyRepository.resultCount,
        videoHistoryRepository.resultCount
    ) { speedCount, videoCount ->
        speedCount + videoCount
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 0)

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
            historyRepository.clearAll()
            videoHistoryRepository.clearAll()
        }
    }

    fun replayOnboarding() {
        viewModelScope.launch { settingsRepository.setOnboardingCompleted(false) }
    }

    fun completeOnboarding() {
        viewModelScope.launch { settingsRepository.setOnboardingCompleted(true) }
    }
}
