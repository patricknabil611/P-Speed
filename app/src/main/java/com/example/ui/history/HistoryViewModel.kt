package com.example.ui.history

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.local.SpeedTestResultEntity
import com.example.data.local.VideoTestResultEntity
import com.example.data.preferences.SettingsRepository
import com.example.data.repository.HistoryRepository
import com.example.data.repository.VideoHistoryRepository
import com.example.domain.model.NetworkType
import com.example.domain.model.UserPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

enum class HistoryFilter {
    ALL,
    WIFI,
    FIVE_G,
    FOUR_G,
    OTHER
}

enum class HistoryCategoryTab {
    SPEED,
    VIDEO
}

data class HistoryUiState(
    val activeCategory: HistoryCategoryTab = HistoryCategoryTab.SPEED,
    val allItems: List<SpeedTestResultEntity> = emptyList(),
    val filteredItems: List<SpeedTestResultEntity> = emptyList(),
    val allVideoItems: List<VideoTestResultEntity> = emptyList(),
    val filteredVideoItems: List<VideoTestResultEntity> = emptyList(),
    val selectedFilter: HistoryFilter = HistoryFilter.ALL,
    val bestDownloadMbps: Double? = null,
    val avgPingMs: Double? = null,
    val isLoading: Boolean = true
)

class HistoryViewModel(
    private val historyRepository: HistoryRepository,
    private val videoHistoryRepository: VideoHistoryRepository,
    private val settingsRepository: SettingsRepository
) : ViewModel() {

    private val selectedFilter = MutableStateFlow(HistoryFilter.ALL)
    private val activeCategory = MutableStateFlow(HistoryCategoryTab.SPEED)

    val preferences: StateFlow<UserPreferences> = settingsRepository.preferencesFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), UserPreferences())

    val uiState: StateFlow<HistoryUiState> = combine(
        historyRepository.allResults,
        videoHistoryRepository.allResults,
        selectedFilter,
        activeCategory
    ) { speedItems, videoItems, filter, category ->
        val filteredSpeed = speedItems.filter { matchesNetworkFilter(it.networkType, filter) }
        val filteredVideo = videoItems.filter { matchesNetworkFilter(it.networkType, filter) }
        HistoryUiState(
            activeCategory = category,
            allItems = speedItems,
            filteredItems = filteredSpeed,
            allVideoItems = videoItems,
            filteredVideoItems = filteredVideo,
            selectedFilter = filter,
            bestDownloadMbps = filteredSpeed.maxOfOrNull { it.downloadMbps },
            avgPingMs = filteredSpeed.takeIf { it.isNotEmpty() }?.map { it.pingMs }?.average(),
            isLoading = false
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = HistoryUiState()
    )

    fun setFilter(filter: HistoryFilter) {
        selectedFilter.value = filter
    }

    fun setCategory(category: HistoryCategoryTab) {
        activeCategory.value = category
    }

    fun deleteResult(id: Long) {
        viewModelScope.launch {
            historyRepository.deleteResult(id)
        }
    }

    fun deleteVideoResult(id: Long) {
        viewModelScope.launch {
            videoHistoryRepository.deleteResult(id)
        }
    }

    private fun matchesNetworkFilter(networkType: String, filter: HistoryFilter): Boolean = when (filter) {
        HistoryFilter.ALL -> true
        HistoryFilter.WIFI -> networkType.equals(NetworkType.WIFI.storageKey, true)
        HistoryFilter.FIVE_G -> networkType.equals(NetworkType.FIVE_G.storageKey, true) ||
            networkType.equals(NetworkType.FIVE_G_NSA.storageKey, true)
        HistoryFilter.FOUR_G -> networkType.equals(NetworkType.FOUR_G.storageKey, true)
        HistoryFilter.OTHER -> !networkType.equals(NetworkType.WIFI.storageKey, true) &&
            !networkType.equals(NetworkType.FIVE_G.storageKey, true) &&
            !networkType.equals(NetworkType.FIVE_G_NSA.storageKey, true) &&
            !networkType.equals(NetworkType.FOUR_G.storageKey, true)
    }
}
